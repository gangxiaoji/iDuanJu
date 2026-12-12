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
  const host = {
    crypto: { md5: () => SIGNATURE },
    error(code, message) {
      const error = new Error(message);
      error.code = code;
      return error;
    },
    log(message) { logs.push(String(message)); },
    http: {
      async get(url) {
        requests.push(String(url));
        const parsed = new URL(url);
        const pathname = parsed.pathname;
        let payload;
        if (pathname === '/x/web-interface/view') {
          payload = { code: 0, data: {
            pages: [{ cid: 24680, from: 'vupload' }],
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
    },
  };

  const context = vm.createContext({ host });
  const executable = source.replace('export default {', 'globalThis.plugin = {');
  assert.notEqual(executable, source, 'expected plugin default export');
  vm.runInContext(executable, context, { filename: 'main.js' });
  return { plugin: context.plugin, requests, logs };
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
