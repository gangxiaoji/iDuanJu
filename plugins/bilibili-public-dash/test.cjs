const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, 'main.js'), 'utf8');
const SIGNATURE = 'DO_NOT_LOG_WBI_SIGNATURE';
const MEDIA_TOKEN = 'DO_NOT_LOG_MEDIA_SIGNATURE';

function dashResponse(qn, overrides = {}) {
  const response = {
    code: 0,
    data: {
      quality: 80,
      accept_quality: [80, 64],
      accept_description: ['1080P 高清', '720P 高清'],
      format: 'dash',
      dash: {
        duration: 180,
        minBufferTime: 1.5,
        video: [{
          id: 80,
          baseUrl: `https://upos-sz-mirrorhw.bilivideo.com/video-from-qn-${qn}.m4s?token=${MEDIA_TOKEN}-${qn}`,
          mimeType: 'video/mp4',
          codecs: 'avc1.640028',
          bandwidth: 8000000,
          width: 1920,
          height: 1080,
          frameRate: '30',
          initializationRange: '0-99',
          indexRange: '100-199',
        }],
        audio: [{
          id: 30280,
          baseUrl: 'https://upos-sz-mirrorhw.bilivideo.com/audio.m4s',
          mimeType: 'audio/mp4',
          codecs: 'mp4a.40.2',
          bandwidth: 192000,
          initializationRange: '0-99',
          indexRange: '100-199',
        }],
      },
    },
  };
  if (Object.prototype.hasOwnProperty.call(overrides, 'quality')) response.data.quality = overrides.quality;
  if (Object.prototype.hasOwnProperty.call(overrides, 'duration')) response.data.dash.duration = overrides.duration;
  if (Object.prototype.hasOwnProperty.call(overrides, 'minBufferTime')) response.data.dash.minBufferTime = overrides.minBufferTime;
  return response;
}

function mp4FallbackResponse() {
  return {
    code: 0,
    data: {
      quality: 64,
      accept_quality: [80, 64],
      accept_description: ['1080P 高清', '720P 高清'],
      format: 'mp4',
      durl: [{
        url: 'https://upos-sz-mirrorhw.bilivideo.com/fallback-720.mp4?token=MP4_SIGNATURE',
      }],
    },
  };
}

function makePlugin(dashOverrides = {}) {
  const requests = [];
  const logs = [];
  const state = { reportRequests: [], reportCode: 0, reportStatus: 200, sessionAvailable: true, csrfAvailable: true, relatedStatus: 200 };
  const host = {
    crypto: { md5: () => SIGNATURE },
    error(code, message) {
      const error = new Error(message);
      error.code = code;
      return error;
    },
    log(message) { logs.push(String(message)); },
    cookie: {
      get(_url, name) {
        if (name === 'SESSDATA') return state.sessionAvailable ? 'fixture-session-not-a-real-credential' : '';
        if (name === 'bili_jct') return state.csrfAvailable ? 'fixture-csrf-not-a-real-credential' : '';
        return '';
      },
    },
    http: {
      async get(url) {
        requests.push(String(url));
        const parsed = new URL(url);
        const pathname = parsed.pathname;
        let payload;
        if (pathname === '/x/web-interface/archive/related') {
          if (state.relatedStatus !== 200) return { status: state.relatedStatus, body: '' };
          payload = { code: 0, data: [
            { aid: 123456, bvid: 'BV1234567890', title: '当前视频应过滤' },
            { aid: 123457, bvid: 'BV1234567891', title: '相关视频甲', duration: 125, owner: { name: '推荐作者' }, stat: { view: 23456 } },
            { aid: 123457, bvid: 'BV1234567891', title: '重复视频' },
            { aid: 123458, bvid: 'BV1234567892', title: '受限视频应过滤', rights: { pay: 1 } },
            { id: 123459, goto: 'live', title: '直播卡片应过滤' },
          ] };
        } else if (pathname === '/x/web-interface/view') {
          payload = { code: 0, data: {
            aid: 123456,
            bvid: 'BV1234567890',
            title: '测试视频详情',
            pages: [{ cid: 24680, page: 1, from: 'vupload' }, { cid: 24681, page: 2, from: 'vupload' }],
            duration: 180,
            rights: {},
          } };
        } else if (pathname === '/x/web-interface/nav') {
          payload = { code: 0, data: {
            isLogin: true,
            wbi_img: {
              img_url: 'https://i0.hdslb.com/bfs/wbi/0123456789abcdef0123456789abcdef.png',
              sub_url: 'https://i0.hdslb.com/bfs/wbi/fedcba9876543210fedcba9876543210.png',
            },
          } };
        } else if (pathname === '/x/player/wbi/playurl') {
          const qn = Number(parsed.searchParams.get('qn'));
          const fnval = Number(parsed.searchParams.get('fnval'));
          if (fnval === 16 && (qn === 127 || qn === 80)) payload = dashResponse(qn, dashOverrides);
          else if (fnval === 1 && qn === 64) payload = mp4FallbackResponse();
          else throw new Error(`Unexpected synthetic playback query: qn=${qn}, fnval=${fnval}`);
        } else {
          throw new Error(`Unexpected synthetic request: ${pathname}`);
        }
        return { status: 200, body: JSON.stringify(payload) };
      },
      async post(url, body, options = {}) {
        state.reportRequests.push({ url: String(url), body: { ...body }, options: { ...options } });
        return { status: state.reportStatus, body: JSON.stringify({ code: state.reportCode, message: 'fixture response' }) };
      },
    },
  };

  const context = vm.createContext({ host });
  const executable = source.replace('export default {', 'globalThis.plugin = {');
  assert.notEqual(executable, source, 'expected plugin default export');
  vm.runInContext(executable, context, { filename: 'main.js' });
  return { plugin: context.plugin, requests, logs, state };
}

test('DASH quality dedupe keeps first source, records probes, hides signed URLs, and retains MP4 fallback', async () => {
  const { plugin, requests, logs } = makePlugin();
  const result = await plugin.play({ id: 'BV1234567890', episodeId: '24680' });

  const playurlRequests = requests.filter((url) => url.includes('/x/player/wbi/playurl'));
  assert.deepEqual(playurlRequests.map((url) => {
    const parsed = new URL(url);
    return [Number(parsed.searchParams.get('qn')), Number(parsed.searchParams.get('fnval'))];
  }), [[127, 16], [80, 16], [64, 1]]);

  const streams = Array.from(result.streams);
  const dash = streams.find((stream) => stream.format === 'dash');
  assert.ok(dash, 'expected a DASH stream');
  assert.equal(streams.filter((stream) => stream.format === 'dash' && stream.qualityId === 80).length, 1, 'duplicate quality must produce one stream');
  assert.equal(dash.qualityId, 80);
  assert.equal(dash.dashSourceQn, 127, 'the first valid source should remain selected after dedupe');
  assert.deepEqual(Array.from(dash.dashProbeQns), [127, 80]);
  assert.match(dash.url, /video-from-qn-127\.m4s/);

  const mp4 = streams.find((stream) => stream.format === 'mp4');
  assert.ok(mp4, 'expected the lower-quality single-segment MP4 fallback');
  assert.match(mp4.url, /fallback-720\.mp4/);

  const diagnosticText = logs.join('\n');
  assert.match(diagnosticText, /source_qn=127, probe_qns=127,80/);
  assert.doesNotMatch(diagnosticText, /w_rid=/i);
  assert.doesNotMatch(diagnosticText, new RegExp(SIGNATURE));
  assert.doesNotMatch(diagnosticText, new RegExp(MEDIA_TOKEN));
  assert.doesNotMatch(diagnosticText, /video-from-qn-127\.m4s|audio\.m4s|fallback-720\.mp4/);
});

for (const testCase of [
  { name: 'quality', overrides: { quality: 50 }, reason: 'candidate_quality_not_allowed' },
  { name: 'duration', overrides: { duration: 86400.5 }, reason: 'invalid_duration' },
  { name: 'minBufferTime', overrides: { minBufferTime: 120.1 }, reason: 'min_buffer_time_above_limit' },
]) {
  test(`global DASH ${testCase.name} rejection logs every representation without URLs`, async () => {
    const { plugin, logs } = makePlugin(testCase.overrides);
    const result = await plugin.play({ id: 'BV1234567890', episodeId: '24680' });
    const diagnosticText = logs.join('\n');

    assert.ok(Array.from(result.streams).some((stream) => stream.format === 'mp4'), 'MP4 fallback remains available');
    for (const qn of [127, 80]) {
      assert.match(diagnosticText, new RegExp(`dash_rep: qn=${qn}, role=video, id=80, size=1920x1080, status=rejected, reason=${testCase.reason}`));
      assert.match(diagnosticText, new RegExp(`dash_rep: qn=${qn}, role=audio, id=30280, status=rejected, reason=${testCase.reason}`));
    }
    assert.doesNotMatch(diagnosticText, new RegExp(MEDIA_TOKEN));
    assert.doesNotMatch(diagnosticText, /w_rid=|video-from-qn-127\.m4s|audio\.m4s/);
  });
}

test('detail recommendations are independent, filtered, deduplicated, and failure-safe', async () => {
  const { plugin, state, requests } = makePlugin();
  const detail = await plugin.detail({ id: 'BV1234567890' });
  assert.equal(detail.title, '测试视频详情');
  assert.deepEqual(Array.from(detail.recommendations, (item) => item.title), ['相关视频甲']);
  assert.equal(detail.recommendations[0].author, '推荐作者');
  assert.equal(detail.recommendations[0].remarks, '2:05');
  assert.match(requests.at(-1), /\/x\/web-interface\/archive\/related\?bvid=BV1234567890/);

  state.relatedStatus = 500;
  const withoutRelated = await plugin.detail({ id: 'BV1234567890' });
  assert.equal(withoutRelated.title, '测试视频详情');
  assert.equal(withoutRelated.recommendations, undefined);
});

test('UGC progress report sends actual seconds only for verified logged-in pages', async () => {
  const { plugin, state } = makePlugin();
  const args = { seriesId: 'BV1234567890', episodeId: '24681', episodeNumber: 2, positionMs: 98765, durationMs: 180000, accumulatedMs: 4500 };
  const initialCount = state.reportRequests.length;

  assert.equal((await plugin.accountReportProgress({ ...args, accumulatedMs: 999 })).ok, false);
  assert.equal((await plugin.accountReportProgress({ ...args, seriesId: 'ss99001', episodeId: '777001' })).ok, false);
  assert.equal((await plugin.accountReportProgress({ ...args, episodeId: '99999', episodeNumber: 3 })).ok, false);
  assert.equal((await plugin.accountReportProgress({ ...args, episodeNumber: 1 })).ok, false);
  assert.equal(state.reportRequests.length, initialCount, 'invalid progress, PGC, CID, and page are never submitted');

  assert.equal((await plugin.accountReportProgress(args)).ok, true);
  assert.deepEqual(state.reportRequests.at(-1).body, {
    aid: '123456', cid: '24681', progress: '98', platform: 'android', csrf: 'fixture-csrf-not-a-real-credential',
  });
  assert.equal(state.reportRequests.at(-1).options.bodyType, 'form');

  state.sessionAvailable = false;
  assert.equal((await plugin.accountReportProgress(args)).ok, false);
  assert.equal(state.reportRequests.length, initialCount + 1);
  state.sessionAvailable = true;
  state.csrfAvailable = false;
  assert.equal((await plugin.accountReportProgress(args)).ok, false);
  assert.equal(state.reportRequests.length, initialCount + 1);
  state.csrfAvailable = true;

  state.reportCode = -101;
  assert.match((await plugin.accountReportProgress(args)).message, /登录已失效/);
  state.reportCode = -111;
  assert.match((await plugin.accountReportProgress(args)).message, /CSRF 校验失败/);
  state.reportCode = 0;
  state.reportStatus = 503;
  assert.match((await plugin.accountReportProgress(args)).message, /HTTP 503/);
});
