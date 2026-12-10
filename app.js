import {transaction, wav} from './storage.js';

const el = id => document.getElementById(id);
const audio = el('audio');
const record = el('record');
const mode = el('mode');
let clips = [];
let selected;
let url;
let selection = 0;
let capture;
const palette = ['#367868', '#98632f', '#576ca0', '#956283', '#537e94'];
const time = seconds => Math.floor(seconds / 60) + ':' + String(Math.floor(seconds % 60)).padStart(2, '0');
function color(name) {
  return palette[Array.from(name).reduce((sum, c) => sum + c.codePointAt(0), 0) % palette.length];
}
function report(error) {
  el('notice').textContent = '操作未完成：' + error.message;
}
function button(label, action) {
  const node = document.createElement('button');
  node.textContent = label;
  node.onclick = () => Promise.resolve(action()).catch(report);
  return node;
}
function library() {
  const list = el('library');
  list.replaceChildren();
  if (!clips.length) list.textContent = '暂无录音';
  for (const clip of clips) {
    const item = document.createElement('li');
    const open = button(clip.name + ' · ' + time(clip.duration), () => select(clip));
    open.setAttribute('aria-current', String(selected?.id === clip.id));
    item.append(open);
    list.append(item);
  }
}
function playhead() {
  if (!selected) return;
  const position = audio.currentTime;
  const marker = selected.markers.findLast(m => m.at <= position);
  el('current').textContent = marker?.name ?? '未标记乐器';
  el('seek').value = position;
  el('clock').textContent = time(position) + ' / ' + time(selected.duration);
}
function render() {
  library();
  el('editor').hidden = !selected;
  el('empty').hidden = !!selected;
  el('title').textContent = selected?.name ?? '回放与乐器标记';
  if (!selected) return;
  const {markers, duration} = selected;
  el('download').download = selected.name + '.wav';
  el('seek').max = duration;
  el('markers').replaceChildren();
  el('band').replaceChildren();
  function segment(length, background) {
    const span = document.createElement('span');
    span.style.width = (100 * length / duration) + '%';
    span.style.background = background;
    el('band').append(span);
  }
  segment(markers[0]?.at ?? duration, 'transparent');
  markers.forEach((marker, index) => {
    const tint = color(marker.name);
    segment((markers[index + 1]?.at ?? duration) - marker.at, tint);
    const item = document.createElement('li');
    item.style.setProperty('--color', tint);
    item.append(button(time(marker.at) + ' · ' + marker.name, () => seek(marker.at)),
      button('移除标记', () => edit(clip => {clip.markers = clip.markers.filter(m => m.at !== marker.at);})));
    el('markers').append(item);
  });
  playhead();
}
async function select(clip) {
  const token = ++selection;
  const blob = clip && await transaction(['audio'], 'readonly', tx => tx.objectStore('audio').get(clip.id));
  if (token !== selection) return;
  if (clip && !blob) throw new Error('找不到录音文件');
  audio.pause();
  if (url) URL.revokeObjectURL(url);
  selected = clip;
  url = blob && URL.createObjectURL(blob);
  if (url) {
    audio.src = url;
    el('download').href = url;
  } else audio.removeAttribute('src');
  audio.load();
  el('instrument').value = '';
  render();
}
function seek(position) {
  audio.currentTime = position;
  playhead();
}
el('seek').oninput = e => seek(Number(e.target.value));
for (const event of ['timeupdate', 'seeking', 'loadedmetadata', 'ended']) audio.addEventListener(event, playhead);

async function edit(change) {
  const id = selected.id;
  let updated;
  await transaction(['clips'], 'readwrite', tx => {
    const store = tx.objectStore('clips');
    const request = store.get(id);
    request.onsuccess = () => {
      updated = request.result;
      if (!updated) return tx.abort();
      change(updated);
      store.put(updated);
    };
  });
  clips = clips.map(clip => clip.id === id ? updated : clip);
  if (selected?.id === id) selected = updated;
  render();
}
el('mark').onclick = () => {
  const name = el('instrument').value.trim();
  if (!name) return el('instrument').focus();
  const at = Math.floor(audio.currentTime * 100) / 100;
  if (audio.ended || at >= selected.duration) {
    el('notice').textContent = '请选择录音结束前的位置。';
    return;
  }
  edit(clip => {
    clip.markers = [...clip.markers.filter(m => m.at !== at), {at, name}].sort((a,b) => a.at - b.at);
  }).catch(report);
};
el('rename').onclick = () => {
  const name = prompt('录音名称', selected.name)?.trim();
  if (name) edit(clip => {clip.name = name;}).catch(report);
};
el('remove').onclick = async () => {
  const {id, name} = selected;
  if (!confirm('删除录音“' + name + '”和它的乐器标记？')) return;
  try {
    await transaction(['audio','clips'], 'readwrite', tx => {
      for (const store of ['audio','clips']) tx.objectStore(store).delete(id);
    });
    clips = clips.filter(clip => clip.id !== id);
    if (selected?.id === id) await select(clips[0]);
    else library();
  } catch (error) {report(error);}
};

mode.onchange = () => {
  el('modeHint').textContent = mode.value === 'raw' ? '保留乐器的起音、泛音和自然衰减。' :
    '请求设备抑制持续底噪，弱音和尾音可能受影响。';
};
function resetCapture() {
  mode.disabled = false;
  record.disabled = false;
  record.textContent = '开始录音';
  el('micState').textContent = '麦克风待机';
  capture = undefined;
}
function release(session) {
  session.stream?.getTracks().forEach(track => track.stop());
  if (session.context) session.context.close().catch(report);
}
async function finish(session) {
  release(session);
  try {
    const blob = wav(session.chunks, session.rate);
    const duration = (blob.size - 44) / (2 * session.rate);
    if (!duration) throw new Error('未采集到音频');
    const created = Date.now();
    const clip = {id:crypto.randomUUID(), created, name:'录音 ' + new Date(created).toLocaleString('zh-CN'),
      duration, markers:[]};
    try {
      await transaction(['clips','audio'], 'readwrite', tx => {
        tx.objectStore('audio').add(blob, clip.id);
        tx.objectStore('clips').add(clip);
      });
    } catch (error) {
      const link = document.createElement('a');
      link.href = URL.createObjectURL(blob);
      link.download = clip.name + '.wav';
      link.textContent = '下载本次录音';
      el('notice').replaceChildren('本地保存失败。', link);
      return;
    }
    clips.unshift(clip);
    await select(clip);
  } catch (error) {report(error);}
  finally {resetCapture();}
}
function stop() {
  if (!capture || capture.stopping) return;
  capture.stopping = true;
  record.disabled = true;
  el('micState').textContent = '正在保存';
  capture.node.port.postMessage('stop');
}
async function start() {
  const session = {chunks:[]};
  record.disabled = mode.disabled = true;
  audio.pause();
  el('notice').textContent = '';
  el('micState').textContent = '正在打开麦克风';
  try {
    session.context = new AudioContext();
    await session.context.resume();
    session.stream = await navigator.mediaDevices.getUserMedia({audio:{
      noiseSuppression:mode.value === 'noise', echoCancellation:false, autoGainControl:false, channelCount:1
    }});
    const context = session.context;
    session.rate = context.sampleRate;
    await context.audioWorklet.addModule('./capture.js');
    const node = new AudioWorkletNode(context, 'mono-capture', {channelCount:1, channelCountMode:'explicit'});
    session.node = node;
    node.port.onmessage = ({data}) => {
      if (data === 'done') finish(session);
      else session.chunks.push(data);
    };
    context.createMediaStreamSource(session.stream).connect(node).connect(context.destination);
    capture = session;
    const track = session.stream.getAudioTracks()[0];
    track.onended = stop;
    const enabled = track.getSettings().noiseSuppression;
    const state = enabled === undefined ? '设备未报告降噪状态' : (enabled ? '设备降噪已开' : '设备降噪已关');
    el('micState').textContent = '录音中 · ' + state;
    record.textContent = '停止并保存';
    record.disabled = false;
    if (track.readyState === 'ended') stop();
  } catch (error) {
    release(session);
    resetCapture();
    report(error);
  }
}
record.onclick = () => capture ? stop() : start();

try {
  clips = await transaction(['clips'], 'readonly', tx => tx.objectStore('clips').getAll());
  clips.sort((a,b) => b.created - a.created);
  await select(clips[0]);
  if (navigator.mediaDevices?.getUserMedia && window.AudioWorkletNode) record.disabled = false;
  else el('notice').textContent = '请通过 HTTPS 或 localhost 在支持麦克风录音的浏览器中打开。';
  mode.options[1].disabled = !navigator.mediaDevices?.getSupportedConstraints().noiseSuppression;
} catch (error) {report(error);}
