const API = 'https://api.bilibili.com';
const PASSPORT = 'https://passport.bilibili.com';
const API_HEADERS = { Referer: 'https://www.bilibili.com/' };
const PASSPORT_HEADERS = { Referer: 'https://www.bilibili.com/' };
const MEDIA_SUFFIX = /(^|\.)(bilivideo\.(com|cn|net)|biliapi\.net|hdslb\.com|biliimg\.com|upos-[a-z0-9-]+\.akamaized\.net)$/i;
const STREAM_HEADERS = {
  Referer: 'https://www.bilibili.com/',
  'User-Agent': 'Mozilla/5.0',
};
const MAX_DANMAKU_INPUT_BYTES = 20 * 1024 * 1024;
const MAX_DANMAKU_OUTPUT_BYTES = 8 * 1024 * 1024;
const DANMAKU_OUTPUT_SLACK_BYTES = 128 * 1024;
const MAX_DANMAKU_ITEMS = 12000;
// fnval is a format bitmask: 1=MP4 and 16=DASH; these format requests are mutually exclusive.
const FNVAL_MP4 = 1;
const FNVAL_DASH = 16;
const QUALITY_NAMES = {
  6: '240P 极速',
  16: '360P 流畅',
  32: '480P 清晰',
  64: '720P 高清',
  74: '720P60 高帧率',
  80: '1080P 高清',
  100: '2K 超清',
  112: '1080P+ 高码率',
  116: '1080P60 高帧率',
  120: '4K 超清',
  125: 'HDR 真彩色',
  126: '杜比视界',
  127: '8K 超高清',
  129: 'HDR Vivid',
};

var __BILI_FFLATE=(()=>{var k=Object.defineProperty;var wr=Object.getOwnPropertyDescriptor;var mr=Object.getOwnPropertyNames;var xr=Object.prototype.hasOwnProperty;var zr=(r,n)=>{for(var t in n)k(r,t,{get:n[t],enumerable:!0})},Ar=(r,n,t,a)=>{if(n&&typeof n=="object"||typeof n=="function")for(let e of mr(n))!xr.call(r,e)&&e!==t&&k(r,e,{get:()=>n[e],enumerable:!(a=wr(n,e))||a.enumerable});return r};var Mr=r=>Ar(k({},"__esModule",{value:!0}),r);var Rr={};zr(Rr,{decompressSync:()=>lr});var h=Uint8Array,S=Uint16Array,Sr=Int32Array,ir=new h([0,0,0,0,0,0,0,0,1,1,1,1,2,2,2,2,3,3,3,3,4,4,4,4,5,5,5,5,0,0,0,0]),ar=new h([0,0,0,0,1,1,2,2,3,3,4,4,5,5,6,6,7,7,8,8,9,9,10,10,11,11,12,12,13,13,0,0]),Ur=new h([16,17,18,0,8,7,9,6,10,5,11,4,12,3,13,2,14,1,15]),or=function(r,n){for(var t=new S(31),a=0;a<31;++a)t[a]=n+=1<<r[a-1];for(var e=new Sr(t[30]),a=1;a<30;++a)for(var c=t[a];c<t[a+1];++c)e[c]=c-t[a]<<5|a;return{b:t,r:e}},sr=or(ir,2),fr=sr.b,Fr=sr.r;fr[28]=258,Fr[258]=28;var hr=or(ar,0),Dr=hr.b,Wr=hr.r,j=new S(32768);for(o=0;o<32768;++o)g=(o&43690)>>1|(o&21845)<<1,g=(g&52428)>>2|(g&13107)<<2,g=(g&61680)>>4|(g&3855)<<4,j[o]=((g&65280)>>8|(g&255)<<8)>>1;var g,o,I=function(r,n,t){for(var a=r.length,e=0,c=new S(n);e<a;++e)r[e]&&++c[r[e]-1];var y=new S(n);for(e=1;e<n;++e)y[e]=y[e-1]+c[e-1]<<1;var p;if(t){p=new S(1<<n);var z=15-n;for(e=0;e<a;++e)if(r[e])for(var U=e<<4|r[e],w=n-r[e],i=y[r[e]-1]++<<w,s=i|(1<<w)-1;i<=s;++i)p[j[i]>>z]=U}else for(p=new S(a),e=0;e<a;++e)r[e]&&(p[e]=j[y[r[e]-1]++]>>15-r[e]);return p},Z=new h(288);for(o=0;o<144;++o)Z[o]=8;var o;for(o=144;o<256;++o)Z[o]=9;var o;for(o=256;o<280;++o)Z[o]=7;var o;for(o=280;o<288;++o)Z[o]=8;var o,ur=new h(32);for(o=0;o<32;++o)ur[o]=5;var o;var Tr=I(Z,9,1);var Cr=I(ur,5,1),W=function(r){for(var n=r[0],t=1;t<r.length;++t)r[t]>n&&(n=r[t]);return n},l=function(r,n,t){var a=n/8|0;return(r[a]|r[a+1]<<8)>>(n&7)&t},Y=function(r,n){var t=n/8|0;return(r[t]|r[t+1]<<8|r[t+2]<<16)>>(n&7)},Ir=function(r){return(r+7)/8|0},Zr=function(r,n,t){return(n==null||n<0)&&(n=0),(t==null||t>r.length)&&(t=r.length),new h(r.subarray(n,t))};var Br=["unexpected EOF","invalid block type","invalid length/literal","invalid distance","stream finished","no stream handler",,"no callback","invalid UTF-8 data","extra field too long","date not in range 1980-2099","filename too long","stream finishing","invalid zip data"],f=function(r,n,t){var a=new Error(n||Br[r]);if(a.code=r,Error.captureStackTrace&&Error.captureStackTrace(a,f),!t)throw a;return a},J=function(r,n,t,a){var e=r.length,c=a?a.length:0;if(!e||n.f&&!n.l)return t||new h(0);var y=!t,p=y||n.i!=2,z=n.i;y&&(t=new h(e*3));var U=function(nr){var tr=t.length;if(nr>tr){if(nr>MAX_DANMAKU_OUTPUT_BYTES+DANMAKU_OUTPUT_SLACK_BYTES)throw new Error("output limit");var er=new h(Math.max(tr*2,nr));er.set(t),t=er}},w=n.f||0,i=n.p||0,s=n.b||0,x=n.l,B=n.d,F=n.m,D=n.n,G=e*8;do{if(!x){w=l(r,i,1);var O=l(r,i+1,3);if(i+=3,O)if(O==1)x=Tr,B=Cr,F=9,D=5;else if(O==2){var P=l(r,i,31)+257,K=l(r,i+10,15)+4,Q=P+l(r,i+5,31)+1;i+=14;for(var T=new h(Q),$=new h(19),u=0;u<K;++u)$[Ur[u]]=l(r,i+u*3,7);i+=K*3;for(var V=W($),vr=(1<<V)-1,cr=I($,V,1),u=0;u<Q;){var X=cr[l(r,i,vr)];i+=X&15;var v=X>>4;if(v<16)T[u++]=v;else{var A=0,E=0;for(v==16?(E=3+l(r,i,3),i+=2,A=T[u-1]):v==17?(E=3+l(r,i,7),i+=3):v==18&&(E=11+l(r,i,127),i+=7);E--;)T[u++]=A}}var d=T.subarray(0,P),m=T.subarray(P);F=W(d),D=W(m),x=I(d,F,1),B=I(m,D,1)}else f(1);else{var v=Ir(i)+4,q=r[v-4]|r[v-3]<<8,L=v+q;if(L>e){z&&f(0);break}p&&U(s+q),t.set(r.subarray(v,L),s),n.b=s+=q,n.p=i=L*8,n.f=w;continue}if(i>G){z&&f(0);break}}p&&U(s+131072);for(var pr=(1<<F)-1,gr=(1<<D)-1,H=i;;H=i){var A=x[Y(r,i)&pr],M=A>>4;if(i+=A&15,i>G){z&&f(0);break}if(A||f(2),M<256)t[s++]=M;else if(M==256){H=i,x=null;break}else{var b=M-254;if(M>264){var u=M-257,C=ir[u];b=l(r,i,(1<<C)-1)+fr[u],i+=C}var N=B[Y(r,i)&gr],R=N>>4;N||f(3),i+=N&15;var m=Dr[R];if(R>3){var C=ar[R];m+=Y(r,i)&(1<<C)-1,i+=C}if(i>G){z&&f(0);break}p&&U(s+131072);var _=s+b;if(s<m){var rr=c-m,yr=Math.min(m,_);for(rr+s<0&&f(3);s<yr;++s)t[s]=a[rr+s]}for(;s<_;++s)t[s]=t[s-m]}}n.l=x,n.p=H,n.b=s,n.f=w,x&&(w=1,n.m=F,n.d=B,n.n=D)}while(!w);return s!=t.length&&y?Zr(t,0,s):t.subarray(0,s)};var Er=new h(0);var Gr=function(r){(r[0]!=31||r[1]!=139||r[2]!=8)&&f(6,"invalid gzip data");var n=r[3],t=10;n&4&&(t+=(r[10]|r[11]<<8)+2);for(var a=(n>>3&1)+(n>>4&1);a>0;a-=!r[t++]);return t+(n&2)},Or=function(r){var n=r.length;return(r[n-4]|r[n-3]<<8|r[n-2]<<16|r[n-1]<<24)>>>0};var qr=function(r,n){return((r[0]&15)!=8||r[0]>>4>7||(r[0]<<8|r[1])%31)&&f(6,"invalid zlib data"),(r[1]>>5&1)==+!n&&f(6,"invalid zlib data: "+(r[1]&32?"need":"unexpected")+" dictionary"),(r[1]>>3&4)+2};function Lr(r,n){return J(r,{i:2},n&&n.out,n&&n.dictionary)}function Pr(r,n){var t=Gr(r);return t+8>r.length&&f(6,"invalid gzip data"),J(r.subarray(t,-8),{i:2},n&&n.out||new h(Or(r)),n&&n.dictionary)}function $r(r,n){return J(r.subarray(qr(r,n&&n.dictionary),-4),{i:2},n&&n.out,n&&n.dictionary)}function lr(r,n){return r[0]==31&&r[1]==139&&r[2]==8?Pr(r,n):(r[0]&15)!=8||r[0]>>4>7||(r[0]<<8|r[1])%31?Lr(r,n):$r(r,n)}var Hr=typeof TextDecoder<"u"&&new TextDecoder,Nr=0;try{Hr.decode(Er,{stream:!0}),Nr=1}catch{}return Mr(Rr);})();

function logDiagnostic(message) {
  try {
    if (host && typeof host.log === 'function') host.log('[Bilibili] ' + String(message || '').slice(0, 300));
  } catch (e) {}
}

function fail(code, message, silentDiagnostic) {
  if (code === 'E_UNSUPPORTED' && !silentDiagnostic) logDiagnostic('E_UNSUPPORTED: ' + message);
  throw host.error(code, message);
}

function pageNumber(value) {
  let n = Math.floor(Number(value || 1));
  if (!isFinite(n) || n < 1) n = 1;
  if (n > 100) n = 100;
  return n;
}

function videoKey(input) {
  const text = String(input || '').trim();
  const bv = /BV[0-9A-Za-z]{10}/i.exec(text);
  if (bv) return { key: 'bvid', value: bv[0] };
  const av = /(?:^|[^a-z])av(\d+)/i.exec(text);
  if (av) return { key: 'aid', value: av[1] };
  fail('E_PARSE', '请输入 Bilibili 视频链接、BV 号或 av 号。');
}

function inspectMediaUrl(raw) {
  const url = typeof raw === 'string' ? raw : '';
  const schemeMatch = /^([a-z][a-z0-9+.-]*):/i.exec(url);
  const scheme = schemeMatch ? schemeMatch[1].toLowerCase() : 'missing';
  const result = { url: '', scheme: scheme, port: 'none', host: 'invalid', accepted: false, reason: 'invalid-url' };
  if (!url || url !== url.trim()) {
    result.reason = 'whitespace-or-empty';
    return result;
  }

  const authorityMatch = /^([a-z][a-z0-9+.-]*):\/\/([^/?#]+)/i.exec(url);
  if (!authorityMatch) return result;
  const authority = authorityMatch[2];
  if (authority.indexOf('@') !== -1) {
    result.reason = 'credentials';
    return result;
  }
  if (/^\[[^\]]+\](?::[0-9]+)?$/.test(authority)) {
    const ipv6Port = /:([0-9]+)$/.exec(authority);
    result.host = 'ip-literal';
    result.port = ipv6Port ? ipv6Port[1] : 'none';
    result.reason = 'ip-literal';
    return result;
  }

  const authorityParts = /^([a-z0-9.-]+)(?::([0-9]+))?$/i.exec(authority);
  if (!authorityParts) return result;
  const hostname = authorityParts[1].toLowerCase();
  const port = authorityParts[2] || 'none';
  result.host = hostname.slice(0, 160);
  result.port = port;

  if (scheme !== 'https') {
    result.reason = 'scheme';
    return result;
  }
  if (port !== 'none' && port !== '443') {
    result.reason = 'port';
    return result;
  }
  const validHostname = hostname.length <= 253 && /^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)(?:\.(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?))*$/i.test(hostname);
  if (!validHostname || /^\d+(?:\.\d+){3}$/.test(hostname)) {
    result.reason = 'ip-literal-or-invalid-host';
    return result;
  }
  const mountainToysHost = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.edge\.mountaintoys\.cn$/i.test(hostname);
  if (!MEDIA_SUFFIX.test(hostname) && !mountainToysHost) {
    result.reason = 'not-whitelisted';
    return result;
  }

  result.url = url;
  result.accepted = true;
  result.reason = 'accepted';
  return result;
}

function safeUrl(raw) {
  const inspected = inspectMediaUrl(raw);
  return inspected.accepted ? inspected.url : '';
}

function safeImageUrl(raw) {
  let url = String(raw || '').trim();
  if (url.indexOf('//') === 0) url = 'https:' + url;
  if (/^http:\/\//i.test(url)) url = 'https://' + url.slice(7);
  return safeUrl(url);
}

function cleanText(raw) {
  return String(raw || '')
    .replace(/<[^>]*>/g, '')
    .replace(/&nbsp;|&#160;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&quot;|&#34;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/\s+/g, ' ')
    .trim();
}

function bytesToLatin1(bytes) {
  let out = '';
  for (let offset = 0; offset < bytes.length; offset += 8192) {
    let chunk = '';
    const end = Math.min(offset + 8192, bytes.length);
    for (let i = offset; i < end; i++) chunk += String.fromCharCode(bytes[i]);
    out += chunk;
  }
  return out;
}

function decodeDanmakuBody(base64) {
  let binary;
  try {
    binary = host.codec.convert(String(base64 || ''), 'base64', 'latin1');
  } catch (e) {
    fail('E_PARSE', 'Bilibili 弹幕响应无法解码。');
  }
  if (!binary) fail('E_PARSE', 'Bilibili 没有返回弹幕内容。');
  if (binary.length > MAX_DANMAKU_INPUT_BYTES) fail('E_PARSE', 'Bilibili 弹幕响应超过大小限制。');

  let start = 0;
  if (binary.length >= 3 && binary.charCodeAt(0) === 0xef && binary.charCodeAt(1) === 0xbb && binary.charCodeAt(2) === 0xbf) start = 3;
  while (start < binary.length && binary.charCodeAt(start) <= 32) start++;
  if (binary.charAt(start) === '<') {
    if (binary.length > MAX_DANMAKU_OUTPUT_BYTES) fail('E_PARSE', 'Bilibili 弹幕 XML 超过大小限制。');
    try { return host.codec.convert(binary, 'latin1', 'utf8').replace(/^\uFEFF/, ''); }
    catch (e) { fail('E_PARSE', 'Bilibili 弹幕 XML 编码无效。'); }
  }

  const compressed = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) compressed[i] = binary.charCodeAt(i) & 255;
  let inflated;
  try {
    inflated = __BILI_FFLATE.decompressSync(compressed, { out: new Uint8Array(MAX_DANMAKU_OUTPUT_BYTES + DANMAKU_OUTPUT_SLACK_BYTES) });
  } catch (e) {
    fail('E_PARSE', 'Bilibili 弹幕压缩数据无法解码。');
  }
  if (inflated.length > MAX_DANMAKU_OUTPUT_BYTES) fail('E_PARSE', 'Bilibili 弹幕解压结果超过大小限制。');
  try {
    return host.codec.convert(bytesToLatin1(inflated), 'latin1', 'utf8').replace(/^\uFEFF/, '');
  } catch (e) {
    fail('E_PARSE', 'Bilibili 弹幕 XML 编码无效。');
  }
}

function readProtoVarint(bytes, state, limit) {
  let value = 0;
  let factor = 1;
  for (let count = 0; count < 10 && state.pos < limit; count++) {
    const byte = bytes[state.pos++];
    if (factor <= 9007199254740991) value += (byte & 127) * factor;
    if ((byte & 128) === 0) return value;
    factor *= 128;
  }
  fail('E_PARSE', 'Bilibili 弹幕 protobuf 字段无效。');
}

function skipProtoField(bytes, state, wire, limit) {
  if (wire === 0) {
    readProtoVarint(bytes, state, limit);
    return;
  }
  if (wire === 1) state.pos += 8;
  else if (wire === 2) state.pos += readProtoVarint(bytes, state, limit);
  else if (wire === 5) state.pos += 4;
  else fail('E_PARSE', 'Bilibili 弹幕 protobuf 类型无效。');
  if (state.pos > limit) fail('E_PARSE', 'Bilibili 弹幕 protobuf 长度无效。');
}

function parseDanmakuElement(bytes, start, end) {
  const state = { pos: start };
  let progress = 0;
  let mode = 1;
  let color = 16777215;
  let content = '';
  while (state.pos < end) {
    const tag = readProtoVarint(bytes, state, end);
    const field = Math.floor(tag / 8);
    const wire = tag % 8;
    if (!field) fail('E_PARSE', 'Bilibili 弹幕 protobuf 字段号无效。');
    if (wire === 0) {
      const value = readProtoVarint(bytes, state, end);
      if (field === 2) progress = value;
      else if (field === 3) mode = value;
      else if (field === 5) color = value;
    } else if (wire === 2) {
      const length = readProtoVarint(bytes, state, end);
      const fieldEnd = state.pos + length;
      if (fieldEnd > end) fail('E_PARSE', 'Bilibili 弹幕 protobuf 长度无效。');
      if (field === 7) content = host.codec.convert(bytesToLatin1(bytes.subarray(state.pos, fieldEnd)), 'latin1', 'utf8');
      state.pos = fieldEnd;
    } else {
      skipProtoField(bytes, state, wire, end);
    }
  }
  if (!content || !isFinite(progress) || progress < 0 || progress > 604800000) return null;
  return { time: progress / 1000, text: cleanText(content).slice(0, 200), color: color, mode: mode };
}

function decodeDanmakuSegment(base64) {
  let binary;
  try { binary = host.codec.convert(String(base64 || ''), 'base64', 'latin1'); }
  catch (e) { fail('E_PARSE', 'Bilibili 弹幕 protobuf 无法解码。'); }
  if (binary.length > MAX_DANMAKU_INPUT_BYTES) fail('E_PARSE', 'Bilibili 弹幕 protobuf 超过大小限制。');
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i) & 255;
  const items = [];
  const state = { pos: 0 };
  while (state.pos < bytes.length) {
    const tag = readProtoVarint(bytes, state, bytes.length);
    const field = Math.floor(tag / 8);
    const wire = tag % 8;
    if (field === 1 && wire === 2) {
      const length = readProtoVarint(bytes, state, bytes.length);
      const end = state.pos + length;
      if (end > bytes.length) fail('E_PARSE', 'Bilibili 弹幕 protobuf 长度无效。');
      const item = parseDanmakuElement(bytes, state.pos, end);
      if (item) items.push(item);
      state.pos = end;
    } else {
      skipProtoField(bytes, state, wire, bytes.length);
    }
  }
  return items;
}

function qualityName(quality, acceptedQualities, descriptions) {
  if (QUALITY_NAMES[quality]) return QUALITY_NAMES[quality];
  const index = acceptedQualities.indexOf(quality);
  const description = Array.isArray(descriptions) ? cleanText(descriptions[index] || '').slice(0, 40) : '';
  return /^[A-Za-z0-9\u3400-\u9fff +_.-]{1,40}$/.test(description) ? description : 'B站清晰度 ' + quality;
}

function qualityList(data) {
  const rows = data && Array.isArray(data.accept_quality) ? data.accept_quality : [];
  const out = [];
  for (let i = 0; i < rows.length; i++) {
    const quality = Number(rows[i]);
    if (isFinite(quality) && quality > 0 && Math.floor(quality) === quality && out.indexOf(quality) === -1) out.push(quality);
  }
  return out;
}

const DASH_LIMITS = { duration: 86400, minBufferTime: 120, bandwidth: 100000000, dimension: 16384, range: 1000000000000 };

function validDashRange(value) {
  const match = /^(0|[1-9][0-9]{0,12})-(0|[1-9][0-9]{0,12})$/.exec(String(value || ''));
  if (!match) return false;
  const start = Number(match[1]);
  const end = Number(match[2]);
  return isFinite(start) && isFinite(end) && start <= end && end <= DASH_LIMITS.range;
}

function validDashFrameRate(value) {
  const text = String(value || '');
  if (text.length > 20 || !/^[0-9]{1,5}(?:\.[0-9]{1,6})?(?:\/[1-9][0-9]{0,4})?$/.test(text)) return false;
  const parts = text.split('/');
  const numerator = Number(parts[0]);
  const denominator = parts.length > 1 ? Number(parts[1]) : 1;
  const rate = numerator / denominator;
  return isFinite(rate) && rate >= 0.1 && rate <= 240;
}

function dashDiagnosticNumber(value, maximum) {
  const number = Number(value);
  return isFinite(number) && number > 0 && number <= maximum && Math.floor(number) === number ? String(number) : 'unknown';
}

function logDashRepresentation(qn, role, raw, status, reason) {
  const row = raw && typeof raw === 'object' ? raw : {};
  logDiagnostic('dash_rep: qn=' + dashDiagnosticNumber(qn, 2147483647) + ', role=' + role +
    ', id=' + dashDiagnosticNumber(row.id, 2147483647) +
    (role === 'video' ? ', size=' + dashDiagnosticNumber(row.width, 2147483647) + 'x' + dashDiagnosticNumber(row.height, 2147483647) : '') +
    ', status=' + status + ', reason=' + reason);
}

function logRejectedDashRepresentations(qn, videos, audios, reason) {
  const groups = [{ role: 'video', rows: videos }, { role: 'audio', rows: audios }];
  for (let groupIndex = 0; groupIndex < groups.length; groupIndex++) {
    const group = groups[groupIndex];
    for (let i = 0; i < group.rows.length; i++) {
      logDashRepresentation(qn, group.role, group.rows[i], 'rejected', reason);
    }
  }
}

function dashTrack(raw, video, onReject) {
  function reject(reason) {
    if (onReject) onReject(reason);
    return null;
  }
  if (!raw || typeof raw !== 'object') return reject('missing_track');
  const id = Number(raw.id);
  if (!isFinite(id) || id < 1 || Math.floor(id) !== id || id > 2147483647) return reject('invalid_id');
  const mimeType = String(raw.mimeType || raw.mime_type || '').toLowerCase();
  const codecs = String(raw.codecs || raw.codec || '').trim();
  const supportedCodec = video
    ? mimeType === 'video/mp4' && /^(?:avc1(?:\.[0-9A-Fa-f]{6})?|avc3(?:\.[0-9A-Fa-f]{6})?|hev1\.[A-Za-z0-9.]{1,40}|hvc1\.[A-Za-z0-9.]{1,40}|av01\.[A-Za-z0-9.]{1,40}|vp09\.[A-Za-z0-9.]{1,40})$/.test(codecs)
    : mimeType === 'audio/mp4' && /^(?:mp4a\.40\.(?:2|5|29)|ac-3|ec-3)$/.test(codecs);
  if (!supportedCodec) return reject('unsupported_mime_or_codec');
  const bandwidth = Number(raw.bandwidth);
  if (!isFinite(bandwidth) || bandwidth < 1 || Math.floor(bandwidth) !== bandwidth || bandwidth > DASH_LIMITS.bandwidth) return reject('invalid_bandwidth');

  let width = 0;
  let height = 0;
  let frameRate = '';
  if (video) {
    width = Number(raw.width);
    height = Number(raw.height);
    frameRate = String(raw.frameRate || raw.frame_rate || '').trim();
    if (!isFinite(width) || !isFinite(height) || width < 1 || height < 1 || Math.floor(width) !== width || Math.floor(height) !== height ||
      width > DASH_LIMITS.dimension || height > DASH_LIMITS.dimension) return reject('invalid_dimensions');
    if (!validDashFrameRate(frameRate)) return reject('invalid_frame_rate');
  }

  const segmentBase = raw.SegmentBase || raw.segment_base || {};
  let initialization = raw.initializationRange || raw.initialization_range || raw.initRange || raw.init_range;
  if (!initialization && segmentBase.Initialization) {
    const init = segmentBase.Initialization;
    initialization = typeof init === 'object' ? (init.range || init.Range) : init;
  }
  const indexRange = raw.indexRange || raw.index_range || segmentBase.indexRange || segmentBase.index_range;
  if (!validDashRange(initialization)) return reject('invalid_initialization_range');
  if (!validDashRange(indexRange)) return reject('invalid_index_range');

  const primary = raw.url || raw.baseUrl || raw.base_url || '';
  const rawUrls = [{ source: 'primary', url: primary }];
  const backups = raw.backupUrls || raw.backup_urls || raw.backupUrl || raw.backup_url || [];
  if (Array.isArray(backups)) {
    for (let i = 0; i < Math.min(backups.length, 20); i++) rawUrls.push({ source: 'backup', url: backups[i] });
  } else if (typeof backups === 'string') {
    rawUrls.push({ source: 'backup', url: backups });
  }
  const urls = [];
  const seen = Object.create(null);
  for (let i = 0; i < rawUrls.length; i++) {
    const inspected = inspectMediaUrl(rawUrls[i].url);
    if (inspected.accepted && !seen[inspected.url]) {
      seen[inspected.url] = true;
      urls.push(inspected.url);
    }
  }
  if (!urls.length) return reject('no_approved_media_url');
  const result = {
    id: id,
    url: urls[0],
    backupUrls: urls.slice(1),
    mimeType: mimeType,
    codecs: codecs,
    bandwidth: bandwidth,
    initializationRange: String(initialization),
    indexRange: String(indexRange),
  };
  if (video) {
    result.width = width;
    result.height = height;
    result.frameRate = frameRate;
  }
  return result;
}

function compatibleDash(data, allowedQualities, requestedQuality, fallbackDuration) {
  const dash = data && data.dash && typeof data.dash === 'object' ? data.dash : null;
  const videos = dash && Array.isArray(dash.video) ? dash.video : [];
  const audios = dash && Array.isArray(dash.audio) ? dash.audio : [];
  if (!videos.length || !audios.length) {
    const reason = !videos.length ? 'missing_video' : 'missing_audio';
    logRejectedDashRepresentations(requestedQuality, videos, audios, reason);
    logDiagnostic('dash_filter: qn=' + dashDiagnosticNumber(requestedQuality, 2147483647) + ', reason=' + reason);
    return [];
  }

  const acceptedQualities = qualityList(data);
  const quality = Number(data && data.quality || 0);
  if (!isFinite(quality) || quality <= 0 || acceptedQualities.indexOf(quality) === -1 && Number(requestedQuality) !== quality &&
    !videos.some(function (row) { return Number(row && row.id) === quality; })) {
    logRejectedDashRepresentations(requestedQuality, videos, audios, 'candidate_quality_not_allowed');
    return [];
  }

  let duration = Number(dash.duration);
  if (!isFinite(duration) || duration <= 0) {
    const milliseconds = Number(data && data.timelength || 0);
    duration = isFinite(milliseconds) && milliseconds > 0 ? milliseconds / 1000 : Number(fallbackDuration || 0);
  }
  if (!isFinite(duration) || duration <= 0 || duration > DASH_LIMITS.duration) {
    logRejectedDashRepresentations(requestedQuality, videos, audios, 'invalid_duration');
    return [];
  }
  let minBufferTime = Number(dash.minBufferTime);
  if (!isFinite(minBufferTime) || minBufferTime <= 0) minBufferTime = 1.5;
  if (minBufferTime > DASH_LIMITS.minBufferTime) {
    logRejectedDashRepresentations(requestedQuality, videos, audios, 'min_buffer_time_above_limit');
    return [];
  }

  const audioTracks = audios.map(function (row) {
    return dashTrack(row, false, function (reason) { logDashRepresentation(requestedQuality, 'audio', row, 'rejected', reason); });
  }).filter(Boolean);
  audioTracks.sort(function (a, b) { return b.bandwidth - a.bandwidth; });
  if (!audioTracks.length) {
    logDiagnostic('dash_filter: qn=' + dashDiagnosticNumber(requestedQuality, 2147483647) + ', reason=no_valid_audio');
    return [];
  }
  const audio = audioTracks[0];
  logDashRepresentation(requestedQuality, 'audio', audio, 'selected', 'highest_bandwidth');
  const output = [];
  const seen = Object.create(null);
  for (let i = 0; i < videos.length; i++) {
    const rawVideo = videos[i];
    const video = dashTrack(rawVideo, true, function (reason) { logDashRepresentation(requestedQuality, 'video', rawVideo, 'rejected', reason); });
    if (!video) continue;
    if (seen[video.id]) {
      logDashRepresentation(requestedQuality, 'video', rawVideo, 'rejected', 'duplicate_quality');
      continue;
    }
    if (allowedQualities.indexOf(video.id) === -1 && video.id !== quality && video.id !== Number(requestedQuality)) {
      logDashRepresentation(requestedQuality, 'video', rawVideo, 'rejected', 'quality_not_allowed');
      continue;
    }
    seen[video.id] = true;
    logDashRepresentation(requestedQuality, 'video', rawVideo, 'selected', 'valid');
    output.push({
      quality: video.id,
      sourceQn: Number(requestedQuality),
      rank: allowedQualities.indexOf(video.id) === -1 ? -video.id : allowedQualities.indexOf(video.id),
      acceptedQualities: acceptedQualities,
      descriptions: data.accept_description,
      format: 'dash',
      url: video.url,
      dash: { duration: duration, minBufferTime: minBufferTime, video: video, audio: audio },
    });
  }
  return output;
}

const WBI_MIXIN_KEY_ENC_TAB = [46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13,37,48,7,16,24,55,40,61,26,17,0,1,60,51,30,4,22,25,54,21,56,59,6,63,57,62,11,36,20,34,44,52];

function wbiKeyFromUrl(raw) {
  const path = String(raw || '').split(/[?#]/, 1)[0];
  const name = path.slice(path.lastIndexOf('/') + 1);
  const match = /^([0-9a-f]{32})\.[a-z0-9]+$/i.exec(name);
  return match ? match[1] : '';
}

function wbiKeysFromNav(data) {
  const image = data && data.wbi_img ? data.wbi_img : {};
  const imgKey = wbiKeyFromUrl(image.img_url);
  const subKey = wbiKeyFromUrl(image.sub_url);
  return imgKey && subKey ? { img: imgKey, sub: subKey } : null;
}

function queryString(params) {
  return Object.keys(params).map(function (key) {
    return encodeURIComponent(key) + '=' + encodeURIComponent(String(params[key]));
  }).join('&');
}

function wbiQueryString(params, keys) {
  if (!keys || !keys.img || !keys.sub) throw new Error('WBI keys unavailable');
  const rawKey = keys.img + keys.sub;
  const mixinKey = WBI_MIXIN_KEY_ENC_TAB.map(function (index) { return rawKey.charAt(index); }).join('').slice(0, 32);
  const signedParams = Object.assign({}, params, { wts: Math.floor(Date.now() / 1000) });
  const signingQuery = Object.keys(signedParams).sort().map(function (key) {
    const value = String(signedParams[key]).replace(/[!'()*]/g, '');
    return encodeURIComponent(key) + '=' + encodeURIComponent(value);
  }).join('&');
  const signature = host.crypto.md5(signingQuery + mixinKey);
  return queryString(signedParams) + '&w_rid=' + encodeURIComponent(signature);
}

function playbackFormat(data) {
  const raw = String(data && data.format || '').toLowerCase();
  return /^[a-z0-9_-]{1,24}$/.test(raw) ? raw : 'unknown';
}

function logPlayQuality(isLogin, cidMatch, endpoint, qn, fnval, fourk, platform, highQuality, data, compatible) {
  const quality = Number(data && data.quality || 0);
  const acceptedQualities = qualityList(data);
  logDiagnostic('play() api: endpoint=' + endpoint + ', isLogin=' + (isLogin === true) + ', cid_match=' + (cidMatch === true) +
    ', qn=' + qn + ', fnval=' + fnval + ', fourk=' + fourk + ', platform=' + platform + ', high_quality=' + highQuality +
    ', quality=' + (isFinite(quality) && quality > 0 ? quality : 0) + ', accept_quality=' + acceptedQualities.join(',') +
    ', format=' + playbackFormat(data) + ', compatible=' + (compatible === true));
}

function compatibleMp4(data, allowedQualities, requestedQuality) {
  const quality = Number(data && data.quality || 0);
  const acceptedQualities = qualityList(data);
  const explicitlyRequested = Number(requestedQuality) === quality;
  if (!isFinite(quality) || quality <= 0 || acceptedQualities.indexOf(quality) === -1 && !explicitlyRequested) return null;

  const format = String(data.format || '').toLowerCase();
  if (format.indexOf('dash') === 0) return null;
  const rows = Array.isArray(data.durl) ? data.durl : [];
  if (rows.length !== 1 || !rows[0] || !rows[0].url) return null;
  const chosen = rows[0];
  const urlLooksMp4 = /\.mp4(?:[?#]|$)/i.test(String(chosen.url || ''));
  if (format ? !/^mp4[a-z0-9]*$/i.test(format) : !urlLooksMp4) return null;

  const rawCandidates = [{ source: 'primary', url: chosen.url }];
  const backups = Array.isArray(chosen.backup_url) ? chosen.backup_url : [];
  for (let i = 0; i < backups.length; i++) rawCandidates.push({ source: 'backup', url: backups[i] });
  const candidates = [];
  const seenUrls = Object.create(null);
  for (let i = 0; i < rawCandidates.length; i++) {
    const candidate = inspectMediaUrl(rawCandidates[i].url);
    if (!candidate.accepted || seenUrls[candidate.url]) continue;
    seenUrls[candidate.url] = true;
    candidates.push({ source: rawCandidates[i].source, url: candidate.url });
  }
  if (!candidates.length) return null;
  return {
    quality: quality,
    rank: allowedQualities.indexOf(quality) === -1 ? -quality : allowedQualities.indexOf(quality),
    acceptedQualities: acceptedQualities,
    descriptions: data.accept_description,
    format: format,
    candidates: candidates,
  };
}

async function jsonGet(url, headers, diagnosticLabel) {
  let res;
  try {
    res = await host.http.get(url, {
      responseType: 'text',
      timeout: 15000,
      headers: headers || API_HEADERS,
    });
  } catch (e) {
    if (diagnosticLabel) logDiagnostic(diagnosticLabel + ': HTTP network-error');
    if (e && e.code) throw e;
    fail('E_NETWORK', '连接 Bilibili 接口失败。');
  }

  const status = Number(res && res.status);
  if (status !== 200) {
    if (diagnosticLabel) logDiagnostic(diagnosticLabel + ': HTTP ' + (status || 'unknown'));
    if (status === 412) fail('E_HTTP', 'Bilibili 接口返回 HTTP 412；当前请求条件未获接受，插件不会尝试绕过限制。');
    fail('E_HTTP', 'Bilibili 接口返回 HTTP ' + (status || '未知状态') + '。');
  }

  let payload;
  try {
    payload = typeof res.body === 'string' ? JSON.parse(res.body) : res.body;
  } catch (e) {
    if (diagnosticLabel) logDiagnostic(diagnosticLabel + ': HTTP ' + status + ', JSON invalid');
    fail('E_PARSE', 'Bilibili 接口返回的内容不是有效 JSON。');
  }
  if (!payload || typeof payload !== 'object') fail('E_PARSE', 'Bilibili 接口没有返回有效数据。');
  if (diagnosticLabel) {
    const code = Number(payload.code);
    logDiagnostic(diagnosticLabel + ': HTTP ' + status + ', code=' + (isFinite(code) ? code : 'invalid'));
  }
  return payload;
}

function inspectQrUrl(raw) {
  const text = typeof raw === 'string' ? raw.trim() : '';
  const match = /^([a-z][a-z0-9+.-]*):\/\/([^/?#]+)(\/[^?#]*)(?:\?[^#]*)?$/i.exec(text);
  if (!match) return { https: false, hostAllowed: false, pathAllowed: false, accepted: false };

  const scheme = match[1].toLowerCase();
  const authority = /^([a-z0-9.-]+)(?::([0-9]+))?$/i.exec(match[2]);
  const host = authority ? authority[1].toLowerCase() : '';
  const port = authority ? authority[2] || '' : '';
  const hostAllowed = !!authority && (!port || port === '443') &&
    (host === 'account.bilibili.com' || host === 'passport.bilibili.com');
  const path = match[3];
  const pathAllowed = (host === 'account.bilibili.com' && path === '/h5/account-h5/auth/scan-web') ||
    (host === 'passport.bilibili.com' &&
      (path === '/h5-app/passport/login/scan' || path === '/qrcode/h5/login'));
  const https = scheme === 'https' && text.slice(0, 8) === 'https://';
  return { https: https, hostAllowed: hostAllowed, pathAllowed: pathAllowed, accepted: https && hostAllowed && pathAllowed };
}

async function api(path, diagnosticLabel) {
  const payload = await jsonGet(API + path, API_HEADERS, diagnosticLabel);
  const code = Number(payload.code);
  if (code !== 0) {
    const message = cleanText(payload.message || '接口错误');
    if (code === -101 || code === -10403) fail('E_LOGIN_REQUIRED', 'Bilibili 要求登录：' + message);
    if (code === -404 || code === 62002 || code === 62012) fail('E_NOT_FOUND', '视频不可见或不存在：' + message);
    fail('E_HTTP', 'Bilibili 接口错误 ' + code + '：' + message);
  }
  if (!payload.data || typeof payload.data !== 'object') fail('E_PARSE', 'Bilibili 接口没有返回数据主体。');
  return payload.data;
}

async function passportApi(path) {
  const payload = await jsonGet(PASSPORT + path, PASSPORT_HEADERS);
  const code = Number(payload.code);
  if (code !== 0) {
    fail('E_HTTP', 'Bilibili 登录接口错误 ' + code + '：' + cleanText(payload.message || '接口错误'));
  }
  if (!payload.data || typeof payload.data !== 'object') fail('E_PARSE', 'Bilibili 登录接口没有返回数据主体。');
  return payload.data;
}

async function profileData() {
  let data;
  try {
    data = await api('/x/web-interface/nav');
  } catch (e) {
    if (e && e.code === 'E_LOGIN_REQUIRED') return { loggedIn: false };
    throw e;
  }
  if (!data.isLogin) return { loggedIn: false };
  const profile = { loggedIn: true, subtitle: 'Bilibili' };
  if (data.mid !== undefined && data.mid !== null) profile.id = String(data.mid);
  const nickname = cleanText(data.uname);
  if (nickname) profile.nickname = nickname;
  const avatar = safeImageUrl(data.face);
  if (avatar) profile.avatar = avatar;
  return profile;
}

async function playbackContext() {
  try {
    const data = await api('/x/web-interface/nav');
    return { loggedIn: data.isLogin === true, wbiKeys: wbiKeysFromNav(data) };
  } catch (e) {
    return { loggedIn: false, wbiKeys: null };
  }
}

function toItem(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const id = String(raw.bvid || (raw.aid ? 'av' + raw.aid : '')).trim();
  const title = cleanText(raw.title || raw.name);
  if (!id || !title) return null;
  const item = { id: id, title: title };
  const cover = safeImageUrl(raw.pic || raw.cover);
  if (cover) item.cover = cover;
  const author = cleanText(raw.author || (raw.owner && raw.owner.name));
  const duration = cleanText(raw.duration);
  const remarks = [];
  if (author) remarks.push(author);
  if (duration) remarks.push(duration);
  if (remarks.length) item.remarks = remarks.join(' · ');
  return item;
}

function listItems(rawItems) {
  const out = [];
  const seen = {};
  const rows = Array.isArray(rawItems) ? rawItems : [];
  for (let i = 0; i < rows.length; i++) {
    const item = toItem(rows[i]);
    if (item && !seen[item.id]) {
      seen[item.id] = true;
      out.push(item);
    }
  }
  return out;
}

function relatedVideoItems(rawItems, currentVideo) {
  const rows = Array.isArray(rawItems) ? rawItems : [];
  const currentAid = String(currentVideo && currentVideo.aid || '');
  const currentBvid = String(currentVideo && currentVideo.bvid || '').toUpperCase();
  const seen = Object.create(null);
  const out = [];
  for (let i = 0; i < rows.length && out.length < 40; i++) {
    const raw = rows[i];
    if (!raw || typeof raw !== 'object' || isRestricted(raw)) continue;
    const aid = String(raw.aid || '');
    const bvid = String(raw.bvid || raw.bv_id || '').toUpperCase();
    if (!aid && !bvid) continue;
    if ((currentAid && aid === currentAid) || (currentBvid && bvid === currentBvid)) continue;
    const item = toItem(raw);
    if (!item) continue;
    const aidKey = aid ? 'aid:' + aid : '';
    const bvidKey = bvid ? 'bvid:' + bvid : '';
    const idKey = 'id:' + item.id.toUpperCase();
    if ((aidKey && seen[aidKey]) || (bvidKey && seen[bvidKey]) || seen[idKey]) continue;
    if (aidKey) seen[aidKey] = true;
    if (bvidKey) seen[bvidKey] = true;
    seen[idKey] = true;
    const author = cleanText(raw.author || raw.author_name || (raw.owner && raw.owner.name) || (raw.upper && raw.upper.name));
    const durationSeconds = Number(raw.duration);
    let durationText = cleanText(raw.duration);
    if (isFinite(durationSeconds) && durationSeconds >= 0 && Math.floor(durationSeconds) === durationSeconds) {
      durationText = Math.floor(durationSeconds / 60) + ':' + String(durationSeconds % 60).padStart(2, '0');
    }
    const playCount = Number(raw.stat && raw.stat.view);
    if (author) item.author = author;
    if (durationText) item.remarks = durationText;
    if (isFinite(playCount) && playCount >= 0) item.playCount = playCount;
    const category = cleanText(raw.tname);
    if (category) item.tags = [category];
    out.push(item);
  }
  return out;
}

async function getVideo(id) {
  const parsed = videoKey(id);
  return api('/x/web-interface/view?' + parsed.key + '=' + encodeURIComponent(parsed.value));
}

function isRestricted(data) {
  const rights = data && data.rights ? data.rights : {};
  return !!(
    Number(rights.pay) > 0 ||
    Number(rights.ugc_pay) > 0 ||
    Number(rights.arc_pay) > 0 ||
    data.is_chargeable_season ||
    data.is_upower_exclusive ||
    data.is_upower_play ||
    data.is_upower_preview
  );
}

function authToken(value) {
  const token = String(value || '').trim();
  return /^[0-9a-f]{32}$/i.test(token) ? token : '';
}

export default {
  async home() {
    return {
      categories: [{ id: 'popular', name: '热门', isHome: true }],
    };
  },

  async category(arg) {
    const id = String((arg && arg.id) || 'popular');
    if (id !== 'popular') fail('E_UNSUPPORTED', '目前只提供 Bilibili 热门视频分类。');
    const page = pageNumber(arg && arg.page);
    const data = await api('/x/web-interface/popular?ps=20&pn=' + page);
    const items = listItems(data.list);
    return {
      items: items,
      page: page,
      hasMore: data.no_more === true ? false : items.length >= 20,
    };
  },

  async search(arg) {
    const keyword = String((arg && arg.keyword) || '').trim();
    if (!keyword) fail('E_PARSE', '请输入搜索关键词。');
    const page = pageNumber(arg && arg.page);
    const data = await api(
      '/x/web-interface/search/type?search_type=video&keyword=' + encodeURIComponent(keyword) + '&page=' + page
    );
    const items = listItems(data.result);
    const totalPages = Number(data.numPages || data.pages || 0);
    return {
      items: items,
      page: page,
      hasMore: totalPages ? page < totalPages : items.length >= 20,
    };
  },

  async detail(arg) {
    const id = String((arg && arg.id) || '').trim();
    const requestKey = videoKey(id);
    const data = await getVideo(id);
    const rawPages = Array.isArray(data.pages) && data.pages.length
      ? data.pages
      : (data.cid ? [{ cid: data.cid, page: 1, part: '正片' }] : []);
    if (!rawPages.length) fail('E_PARSE', '视频详情中没有可用的分 P 信息。');

    const episodes = [];
    for (let i = 0; i < rawPages.length; i++) {
      const p = rawPages[i] || {};
      if (!p.cid) continue;
      const part = cleanText(p.part || '正片');
      episodes.push({
        id: String(p.cid),
        name: 'P' + String(p.page || i + 1) + ' · ' + part,
      });
    }
    if (!episodes.length) fail('E_PARSE', '视频详情中没有有效的分 P。');

    const result = {
      title: cleanText(data.title) || id,
      desc: cleanText(data.desc),
      lines: [{ name: 'Bilibili', episodes: episodes }],
    };
    const cover = safeImageUrl(data.pic);
    if (cover) result.cover = cover;
    try {
      const related = await api(
        '/x/web-interface/archive/related?' + requestKey.key + '=' + encodeURIComponent(requestKey.value),
        'detail related',
      );
      const recommendations = relatedVideoItems(related, data);
      if (recommendations.length) result.recommendations = recommendations;
    } catch (e) {
      logDiagnostic('detail related: unavailable code=' + String(e && e.code || 'unknown').slice(0, 24));
    }
    return result;
  },

  async play(arg) {
    const id = String((arg && arg.id) || '').trim();
    const cid = String((arg && arg.episodeId) || '').trim();
    if (!/^\d+$/.test(cid)) fail('E_PARSE', '缺少有效的分 P 标识。');

    const parsed = videoKey(id);
    const video = await api('/x/web-interface/view?' + parsed.key + '=' + encodeURIComponent(parsed.value));
    if (isRestricted(video)) {
      fail('E_LOGIN_REQUIRED', '该视频标记为付费或会员专享；插件不会尝试绕过权限。');
    }
    const pages = Array.isArray(video.pages) ? video.pages : [];
    const current = pages.find(function (p) { return String(p.cid) === cid; });
    if (pages.length && !current) fail('E_NOT_FOUND', '这个分 P 不属于当前视频。');
    if (current && current.from && current.from !== 'vupload') {
      fail('E_UNSUPPORTED', '分 P 来源类型不受支持：' + cleanText(current.from).slice(0, 32), true);
    }

    // accept_quality from qn=127 is not exhaustive; explicitly probe the normal-login 1080P tier.
    const context = await playbackContext();
    const isLogin = context.loggedIn;
    const wbiKeys = context.wbiKeys;
    const dashEndpoint = wbiKeys ? 'wbi' : 'legacy';
    const cidMatch = !pages.length || Boolean(current);
    const firstQn = 127;
    const firstFnval = FNVAL_DASH;
    const firstFourk = 1;
    const firstParams = {};
    firstParams[parsed.key] = parsed.value;
    firstParams.cid = cid;
    firstParams.qn = firstQn;
    firstParams.fnval = firstFnval;
    firstParams.fourk = firstFourk;
    let firstData = {};
    try {
      const firstPath = dashEndpoint === 'wbi'
        ? '/x/player/wbi/playurl?' + wbiQueryString(firstParams, wbiKeys)
        : '/x/player/playurl?' + queryString(firstParams);
      firstData = await api(firstPath, 'playurl ' + dashEndpoint + ' qn=127 fnval=' + firstFnval + ' platform=web');
    } catch (_) {
      logPlayQuality(isLogin, cidMatch, dashEndpoint, firstQn, firstFnval, firstFourk, 'web', 0, null, false);
      firstData = {};
    }
    let acceptedQualities = qualityList(firstData);
    const firstDashSelections = compatibleDash(firstData, acceptedQualities, firstQn, Number(video.duration || 0));
    logPlayQuality(isLogin, cidMatch, dashEndpoint, firstQn, firstFnval, firstFourk, 'web', 0, firstData, firstDashSelections.length > 0);

    const groups = [];
    const groupsByQuality = Object.create(null);
    function includeQuality(selection) {
      if (!selection || (selection.format === 'dash' ? !selection.dash : !selection.candidates || !selection.candidates.length)) return;
      const key = String(selection.quality);
      let group = groupsByQuality[key];
      if (!group) {
        group = {
          quality: selection.quality,
          rank: selection.rank,
          name: qualityName(selection.quality, selection.acceptedQualities, selection.descriptions),
          url: '',
          source: '',
          format: '',
          dash: null,
          dashSourceQn: null,
          dashProbeQns: [],
        };
        groupsByQuality[key] = group;
        groups.push(group);
      }
      if (selection.format === 'dash') {
        const sourceQn = Number(selection.sourceQn);
        if (isFinite(sourceQn) && sourceQn > 0 && group.dashProbeQns.indexOf(sourceQn) === -1) group.dashProbeQns.push(sourceQn);
        if (group.format !== 'dash') {
          group.format = 'dash';
          group.url = selection.url;
          group.dash = selection.dash;
          group.source = 'primary';
          group.dashSourceQn = sourceQn;
        }
        return;
      }
      if (group.format === 'dash') return;
      const candidate = selection.candidates[0];
      if (!group.url || (group.source !== 'primary' && candidate.source === 'primary')) {
        group.url = candidate.url;
        group.source = candidate.source;
        group.format = 'mp4';
      }
    }

    function includeDashSelections(selections) {
      for (let i = 0; i < selections.length; i++) includeQuality(selections[i]);
    }

    includeDashSelections(firstDashSelections);
    function mergeAcceptedQualities(data) {
      const rows = qualityList(data);
      for (let i = 0; i < rows.length; i++) {
        if (acceptedQualities.indexOf(rows[i]) === -1) acceptedQualities.push(rows[i]);
      }
    }
    async function probe(endpoint, qn, fnval, fourk, extras) {
      const params = {};
      params[parsed.key] = parsed.value;
      params.cid = cid;
      params.qn = qn;
      params.fnval = fnval;
      params.fourk = fourk;
      const extra = extras || {};
      Object.keys(extra).forEach(function (key) { params[key] = extra[key]; });
      const platform = params.platform || 'web';
      const highQuality = Number(params.high_quality || 0);
      const label = 'playurl ' + endpoint + ' qn=' + qn + ' fnval=' + fnval + ' platform=' + platform;
      try {
        const path = endpoint === 'wbi'
          ? '/x/player/wbi/playurl?' + wbiQueryString(params, wbiKeys)
          : '/x/player/playurl?' + queryString(params);
        const response = await api(path, label);
        const allowed = acceptedQualities.concat(qualityList(response));
        const dashSelections = compatibleDash(response, allowed, qn, Number(video.duration || 0));
        const selection = compatibleMp4(response, allowed, qn);
        logPlayQuality(isLogin, cidMatch, endpoint, qn, fnval, fourk, platform, highQuality, response, Boolean(selection) || dashSelections.length > 0);
        mergeAcceptedQualities(response);
        return { response: response, selection: selection, dashSelections: dashSelections };
      } catch (e) {
        logPlayQuality(isLogin, cidMatch, endpoint, qn, fnval, fourk, platform, highQuality, null, false);
        return { response: null, selection: null, dashSelections: [], error: e };
      }
    }

    const dash80 = await probe(dashEndpoint, 80, FNVAL_DASH, 1, {});
    includeDashSelections(dash80.dashSelections);

    // HTML5 high-quality is MP4-only; request it only after DASH did not provide a valid 1080P track.
    if (!groupsByQuality['80']) {
      if (wbiKeys) {
        const wbi80Mp4 = await probe('wbi', 80, FNVAL_MP4, 1, {});
        includeQuality(wbi80Mp4.selection);
        if (!groupsByQuality['80']) {
          const html5_80Mp4 = await probe('wbi', 80, FNVAL_MP4, 1, { platform: 'html5', high_quality: 1 });
          includeQuality(html5_80Mp4.selection);
        }
      } else {
        const legacy80Mp4 = await probe('legacy', 80, FNVAL_MP4, 1, {});
        includeQuality(legacy80Mp4.selection);
      }
    }

    const candidateQualities = acceptedQualities.slice();
    if (candidateQualities.indexOf(80) === -1) candidateQualities.unshift(80);
    for (let i = 0; i < candidateQualities.length; i++) {
      const requestedQuality = candidateQualities[i];
      if (requestedQuality === 80) continue;
      const endpoint = wbiKeys ? 'wbi' : 'legacy';
      const result = await probe(endpoint, requestedQuality, FNVAL_MP4, 1, {});
      includeQuality(result.selection);
    }

    if (!groups.length) {
      fail('E_UNSUPPORTED', 'Bilibili 返回的清晰度中没有通过校验的 DASH 双轨或单段 MP4。', true);
    }
    groups.sort(function (a, b) { return Number(b.quality) - Number(a.quality); });
    const streams = groups.map(function (group) {
      logDiagnostic('play() stream: name=' + group.name + ', quality=' + group.quality + ', format=' + group.format +
        (group.format === 'dash' ? ', source_qn=' + group.dashSourceQn + ', probe_qns=' + group.dashProbeQns.join(',') : ''));
      const stream = {
        name: group.name,
        url: group.url,
        format: group.format,
        headers: STREAM_HEADERS,
      };
      if (group.format === 'dash') {
        stream.qualityId = group.quality;
        stream.dashSourceQn = group.dashSourceQn;
        stream.dashProbeQns = group.dashProbeQns;
        stream.dash = group.dash;
      }
      return stream;
    });
    return {
      streams: streams,
    };
  },

  async danmaku(arg) {
    const cid = String((arg && (arg.episodeId || arg.episodeKey)) || '').trim();
    if (!/^\d+$/.test(cid)) fail('E_PARSE', '缺少有效的分 P 标识，无法获取 Bilibili 弹幕。');
    const id = String((arg && (arg.id || arg.seriesId)) || '').trim();
    let cidMatch = 'unverified';
    let duration = 360;
    if (id) {
      const video = await getVideo(id);
      const pages = Array.isArray(video.pages) ? video.pages : [];
      const current = pages.find(function (p) { return String(p.cid) === cid; });
      if (pages.length && !current) fail('E_NOT_FOUND', '这个弹幕分 P 不属于当前视频。');
      cidMatch = pages.length ? Boolean(current) : 'unverified';
      const rawDuration = Number((current && current.duration) || video.duration || 0);
      if (isFinite(rawDuration) && rawDuration > 0) duration = rawDuration;
    }

    let segmentCount = Math.max(1, Math.ceil(duration / 360));
    const segmentLimit = 58;
    const segmentLimitReached = segmentCount > segmentLimit;
    segmentCount = Math.min(segmentCount, segmentLimit);
    const items = [];
    let segmentsOk = 0;
    let segmentError = false;
    let truncated = segmentLimitReached;
    for (let segment = 1; segment <= segmentCount; segment++) {
      let response;
      try {
        response = await host.http.get(API + '/x/v2/dm/web/seg.so?type=1&oid=' + encodeURIComponent(cid) + '&segment_index=' + segment, {
          responseType: 'base64',
          timeout: 15000,
          headers: API_HEADERS,
        });
      } catch (e) {
        if (e && e.code) throw e;
        segmentError = true;
        break;
      }
      if (Number(response && response.status) !== 200) {
        segmentError = true;
        break;
      }
      try {
        const segmentItems = decodeDanmakuSegment(response && response.body);
        segmentsOk++;
        const remaining = MAX_DANMAKU_ITEMS - items.length;
        if (segmentItems.length > remaining) {
          for (let i = 0; i < remaining; i++) items.push(segmentItems[i]);
          truncated = true;
          break;
        }
        for (let i = 0; i < segmentItems.length; i++) items.push(segmentItems[i]);
      } catch (e) {
        segmentError = true;
        break;
      }
    }
    if (items.length) {
      if (segmentError) truncated = true;
      logDiagnostic('danmaku(): endpoint=web/seg.so, cid_match=' + cidMatch + ', segments_ok=' + segmentsOk +
        ', segments_requested=' + segmentCount + ', items=' + items.length + ', truncated=' + truncated + ', segment_error=' + segmentError + ', format=protobuf');
      return { items: items, truncated: truncated };
    }

    // Keep response bytes intact for legacy XML fallback; the host must not text-decode raw-deflate.
    let res;
    try {
      res = await host.http.get('https://comment.bilibili.com/' + encodeURIComponent(cid) + '.xml', {
        responseType: 'base64',
        timeout: 15000,
        headers: API_HEADERS,
      });
    } catch (e) {
      if (e && e.code) throw e;
      fail('E_NETWORK', '获取 Bilibili 弹幕失败。');
    }
    const status = Number(res && res.status);
    if (status !== 200) fail('E_HTTP', 'Bilibili 弹幕接口返回 HTTP ' + (status || '未知状态') + '。');
    const xml = decodeDanmakuBody(res && res.body);
    const emptyRoot = /<i(?:\s[^>]*)?\s*\/>/i.test(xml);
    const hasRoot = /<i(?:\s[^>]*)?>/i.test(xml) && /<\/i\s*>/i.test(xml);
    if (!xml.trim() || (!emptyRoot && !hasRoot)) fail('E_PARSE', 'Bilibili 没有返回有效的弹幕 XML。');
    const xmlItems = (xml.match(/<d\b[^>]*\bp\s*=\s*"[^"]+"[^>]*>[\s\S]*?<\/d>/gi) || []).length;
    logDiagnostic('danmaku(): endpoint=web/seg.so, cid_match=' + cidMatch + ', segments_ok=' + segmentsOk +
      ', segments_requested=' + segmentCount + ', proto_items=0, segment_error=' + segmentError +
      ', fallback=xml, xml_items=' + xmlItems);
    if (xmlItems) return { xml: xml };
    return { items: [], truncated: truncated };
  },

  async authQrStart() {
    const payload = await jsonGet(PASSPORT + '/x/passport-login/web/qrcode/generate', PASSPORT_HEADERS, 'authQrStart');
    const code = Number(payload.code);
    if (code !== 0) fail('E_HTTP', 'Bilibili 登录接口错误 ' + (isFinite(code) ? code : 'unknown') + '。');
    const data = payload.data && typeof payload.data === 'object' ? payload.data : {};
    const rawKey = typeof data.qrcode_key === 'string' ? data.qrcode_key : '';
    const token = authToken(rawKey);
    const qrUrl = typeof data.url === 'string' ? data.url.trim() : '';
    const qrCheck = inspectQrUrl(qrUrl);
    logDiagnostic('authQrStart fields: key_present=' + Boolean(rawKey) + ', key_length=' + rawKey.length +
      ', key_format_valid=' + Boolean(token) + ', qr_https=' + qrCheck.https +
      ', qr_host_allowed=' + qrCheck.hostAllowed + ', qr_path_allowed=' + qrCheck.pathAllowed);
    if (!token || !qrCheck.accepted) {
      fail('E_PARSE', 'Bilibili 没有返回有效的扫码登录二维码。');
    }
    return { token: token, qrUrl: qrUrl, expiresIn: 180 };
  },

  async authQrPoll(arg) {
    const token = authToken(arg && arg.token);
    if (!token) fail('E_PARSE', '缺少有效的 Bilibili 扫码会话。');
    const data = await passportApi('/x/passport-login/web/qrcode/poll?qrcode_key=' + encodeURIComponent(token));
    const code = Number(data.code);
    if (code === 86101) return { status: 'waiting' };
    if (code === 86090) return { status: 'scanned' };
    if (code === 86038) return { status: 'expired', message: '二维码已过期，请重新发起登录。' };
    if (code === 0) {
      const profile = await profileData();
      if (!profile.loggedIn) {
        return { status: 'failed', message: 'Bilibili 已确认扫码，但登录状态尚未验证，请重试或重新扫码。' };
      }
      return { status: 'confirmed' };
    }
    const message = cleanText(data.message || 'Bilibili 未能完成扫码登录。').slice(0, 120);
    return { status: 'failed', message: message };
  },

  async accountProfile() {
    return profileData();
  },

  async accountReportProgress(arg) {
    const seriesId = String(arg && arg.seriesId || '').trim();
    if (/^ss[1-9][0-9]*$/i.test(seriesId)) {
      return { ok: false, message: '当前版本暂不支持番剧或影视剧的云端进度同步。' };
    }
    let requestKey;
    try { requestKey = videoKey(seriesId); }
    catch (e) { return { ok: false, message: '仅支持已验证的 Bilibili 普通投稿视频。' }; }
    const cid = String(arg && arg.episodeId || '').trim();
    const episodeNumber = Number(arg && arg.episodeNumber);
    const positionMs = Number(arg && arg.positionMs);
    const durationMs = Number(arg && arg.durationMs);
    const accumulatedMs = Number(arg && arg.accumulatedMs);
    if (!/^[1-9][0-9]*$/.test(cid) || !isFinite(episodeNumber) || episodeNumber < 1 ||
        !isFinite(positionMs) || positionMs <= 0 || !isFinite(accumulatedMs) || accumulatedMs < 1000) {
      return { ok: false, message: '播放尚未达到有效进度上报条件。' };
    }
    const sessdata = host.cookie.get(API + '/', 'SESSDATA');
    if (!sessdata) return { ok: false, message: 'Bilibili 登录已失效，请先重新登录。' };
    const csrf = host.cookie.get(API + '/', 'bili_jct');
    if (!csrf) return { ok: false, message: '缺少 Bilibili CSRF 凭据，请重新登录后再试。' };
    try {
      const video = await getVideo(seriesId);
      if (isRestricted(video)) return { ok: false, message: '受限视频不提交云端进度。' };
      const aid = String(video.aid || '').trim();
      if (!/^[1-9][0-9]*$/.test(aid)) return { ok: false, message: '视频详情未返回有效 aid。' };
      const pages = Array.isArray(video.pages) ? video.pages : [];
      const page = pages.find(function (p) { return String(p && p.cid || '') === cid; });
      if (pages.length && !page) return { ok: false, message: '分 P 不属于当前视频，未提交进度。' };
      if (!pages.length && String(video.cid || '') !== cid) return { ok: false, message: '无法验证当前分 P，未提交进度。' };
      if (page && Number(page.page) > 0 && Number(page.page) !== Math.floor(episodeNumber)) {
        return { ok: false, message: '分 P 序号与视频详情不匹配，未提交进度。' };
      }
      let progress = Math.floor(positionMs / 1000);
      if (isFinite(durationMs) && durationMs > 0) progress = Math.min(progress, Math.floor(durationMs / 1000));
      if (progress < 1) return { ok: false, message: '实际播放进度不足 1 秒，未提交。' };
      const response = await host.http.post(API + '/x/v2/history/report', {
        aid: aid,
        cid: cid,
        progress: String(progress),
        platform: 'android',
        csrf: csrf,
      }, {
        bodyType: 'form',
        responseType: 'text',
        timeout: 15000,
        headers: API_HEADERS,
      });
      const status = Number(response && response.status);
      if (status !== 200) return { ok: false, message: 'Bilibili 进度接口 HTTP ' + (status || '未知状态') + '。' };
      let payload;
      try { payload = typeof response.body === 'string' ? JSON.parse(response.body) : response.body; }
      catch (e) { return { ok: false, message: 'Bilibili 进度接口响应格式异常。' }; }
      const code = Number(payload && payload.code);
      if (code === 0) return { ok: true, message: '已同步 Bilibili 观看进度。' };
      if (code === -101) return { ok: false, message: 'Bilibili 登录已失效，请重新登录后同步。' };
      if (code === -111) return { ok: false, message: 'Bilibili CSRF 校验失败，请重新登录后同步。' };
      return { ok: false, message: 'Bilibili 未接受本次进度（' + (isFinite(code) ? code : '响应无效') + '）。' };
    } catch (e) {
      const code = String(e && e.code || '');
      if (code === 'E_LOGIN_REQUIRED') return { ok: false, message: 'Bilibili 登录已失效，请重新登录后同步。' };
      return { ok: false, message: 'Bilibili 进度同步失败，请稍后重试。' };
    }
  },

  async accountLogout() {
    // The i短剧 host clears this plugin's isolated Cookie Jar after logout succeeds.
    return { ok: true };
  },
};
