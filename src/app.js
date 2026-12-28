import {Catalogs,request} from './library.js';
const catalogs=new Catalogs();
let DATA_ROOT,MEDIA_ROOT,CHARA_DATA_ROOT,CHARA_EMOTION_ROOT,BG_DATA_ROOT;
const EMOTION_KEYS = ["anger", "bepeevish", "dull", "elated", "exclamation", "exclaques", "flash", "flower", "heart", "imagination", "laugh", "panic", "question", "shock", "shy", "silence", "sleepy", "speak", "spirits", "sweat", "trouble", "twinkle"];

const LIVE2D_TAG = 'Live2DTag';
const L2D_DEFAULT_IDLE_MOTION = 'scene01_loop';

const L2D_GROUP_PRIORITY = [
  'Scene',
  'FaceEmotion',
  'FaceAngle',
  'EyeEmotion',
  'EyeOpen',
  'EyebrowEmotion',
  'MouthEmotion',
  'LipSync',
];
const L2D_LIP_SYNC = {
  layer: 'LipSync',
  mouthParameterPrefix: 'ParamMouthOpenY',
  suffixPattern: /^\d+$/,
  targetWaitSec: 0.06,
  blendModeSwitchTimeBeforeEnd: 0.3,
  lowFreqThreshold: 14700,
  midFreqThreshold: 29400,
  highFreqThreshold: 44100,
  lowFreqEnhancer: 1,
  midFreqEnhancer: 10,
  highFreqEnhancer: 100,
  maxMouthYSize: 150,
  webGLPeakLevelMultiplier: 7,
};
const AUTO_CHECK_MS = 100;
const AUTO_AFTER_VOICE_MS = 350;
const MOSAIC_PIXEL_DIV_X = 80;
const MOSAIC_PIXEL_DIV_Y = 45;
const MOSAIC_PADDING_PX = 2;
const LIVE2D_STAGE_SCALE_X = 1;
const SCENE_SHAKE_MAX_MS = 1800;


const el = {};
const app = {
  index: null,
  globalAudio: { cues: {} },
  emotionAssets: new Map(),
  backgroundAssets: new Map(),
  story: null,
  storyMeta: null,
  script: null,
  current: -1,
  running: false,
  auto: false,
  autoTimer: null,
  fastForward: false,
  fastForwardGeneration: 0,
  aspect169: false,
  language: 'cn',
  playerName: "",
  runToken: 0,
  asyncToken: 0,
  labels: new Map(),
  registry: null,
  controller: null,
  characters: [],
  roomsByCharacter: new Map(),
  selectedCharacter: null,
};

document.addEventListener('DOMContentLoaded', async () => {
  bindElements();
  bindEvents();
  app.registry = buildCommandRegistry();
  app.controller = new NovelModelController();
  exposeManualReader();
  updateLanguageButtons();
  try{await loadIndex()}catch(e){document.querySelector('#grid').textContent='读取失败：'+e.message;throw e}
});

function bindElements() {
  for (const id of [
    'characterView', 'roomView', 'playView', 'characterGrid', 'backToCharactersBtn',
    'languageToggleBtn', 'roomLanguageToggleBtn', 'playerNameBtn', 'roomPlayerNameBtn',
    'backToRoomsBtn', 'settingsBtn', 'settingsPanel', 'closeSettingsBtn', 'roomCharacterName', 'roomCount',
    'storyCount', 'storyList', 'storyTitle', 'storyMeta', 'stage', 'live2dCanvas',
    'bgLayer', 'mosaicLayer', 'fallbackTexture', 'sceneLayer', 'screenEffectLayer', 'transitionLayer', 'fadeLayer', 'motionBadge', 'statusLine',
    'messageBox', 'speaker', 'message', 'prevBtn', 'nextBtn', 'stepBtn', 'autoBtn', 'controls',
    'seek', 'position', 'commandList', 'modelInfo', 'stateInfo', 'fitBtn', 'aspect169Btn', 'reloadBtn', 'mosaicMode', 'showProgress', 'textOpacity', 'textOpacityTxt',
  ]) {
    el[id] = document.getElementById(id);
  }
}

function bindEvents() {
  el.backToCharactersBtn.addEventListener('click', () => showView('characters'));
  el.backToRoomsBtn.addEventListener('click', () => {
    leaveCinema();
  });
  el.settingsBtn.addEventListener('click', () => toggleSettingsPanel());
  for (const button of [el.playerNameBtn, el.roomPlayerNameBtn]) button?.addEventListener('click', editPlayerName);
  for (const button of [el.languageToggleBtn, el.roomLanguageToggleBtn]) {
    button?.addEventListener('click', () => toggleLanguage());
  }
  el.closeSettingsBtn.addEventListener('click', () => closeSettingsPanel());
  el.nextBtn.addEventListener('click', () => { app.controller.sound.unlock(); nextText(); });
  el.prevBtn.addEventListener('click', () => { app.controller.sound.unlock(); previousText(); });
  el.stepBtn.addEventListener('click', () => { app.controller.sound.unlock(); stepCommand(); });
  el.autoBtn.addEventListener('click', () => { app.controller.sound.unlock(); toggleAuto(); });
  el.seek.addEventListener('change', () => {
    const index=seekLine(Number(el.seek.value));
    if(index!=null) jumpTo(index);
  });
  el.stage.addEventListener('click', () => { app.controller.sound.unlock(); nextText(); });
  el.showProgress.addEventListener('change', () => applyProgressVisibility(el.showProgress.checked));
  el.mosaicMode.addEventListener('change', () => {
    const enabled = el.mosaicMode.checked;
    app.controller.live2d.setMosaicEnabled(enabled);
    prefs.options.dynamicMosaic = enabled;
    save();
    notice('动态马赛克已' + (enabled ? '开启' : '关闭'));
  });
  el.fitBtn.addEventListener('click', () => app.controller.live2d.fit());
  el.aspect169Btn.addEventListener('click', () => setAspect169Mode(!app.aspect169));
  el.reloadBtn.addEventListener('click', () => playScene(app.story.id,false));
  el.textOpacity.addEventListener('input', () => applyTextOpacity(Number(el.textOpacity.value)));
  document.addEventListener('keydown', handleFastForwardKeyDown);
  document.addEventListener('keyup', handleFastForwardKeyUp);
  window.addEventListener('blur', () => stopFastForward());
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) stopFastForward();
  });
  document.addEventListener('pointerdown', () => app.controller.sound.unlock());
  document.querySelectorAll('.tab').forEach((tab) => {
    tab.addEventListener('click', () => switchTab(tab.dataset.tab));
  });
  window.addEventListener('resize', () => app.controller.live2d.fit());
  applyProgressVisibility(el.showProgress.checked);
  applyTextOpacity(Number(el.textOpacity.value));
  updateAspect169Button();
}

function setAspect169Mode(enabled) {
  app.aspect169 = !!enabled;
  updateAspect169Button();
  app.controller?.live2d?.fit();
}

function updateAspect169Button() {
  if (!el.aspect169Btn) return;
  el.aspect169Btn.classList.toggle('active', app.aspect169);
  el.aspect169Btn.setAttribute('aria-pressed', String(app.aspect169));
  el.aspect169Btn.title = app.aspect169 ? '恢复原始画面' : '让 Live2D 等比铺满当前显示区域';
}
function applyProgressVisibility(visible) {
  el.controls.hidden = !visible;
}

function applyTextOpacity(value) {
  const numericValue = Number(value);
  const opacity = clamp(Number.isFinite(numericValue) ? numericValue : 0.82, 0, 1);
  document.documentElement.style.setProperty('--message-box-alpha', opacity.toFixed(2));
  document.documentElement.style.setProperty('--message-box-border-alpha', opacity <= 0.01 ? '0' : '0.14');
  document.documentElement.style.setProperty('--message-box-blur', opacity <= 0.01 ? '0px' : '6px');
  if (el.textOpacityTxt) el.textOpacityTxt.textContent = `${Math.round(opacity * 100)}%`;
}

async function loadIndex() {
  await catalogs.refresh();
  if(location.hash==='#scan'){tab='游戏扫描';catalogs.source='game'}
  activateSource();
  await initCinema();
  bindLibrary();
}

function activateSource(){
  MEDIA_ROOT=catalogs.root;
  DATA_ROOT=MEDIA_ROOT+'data/';
  CHARA_DATA_ROOT=DATA_ROOT+'chara/';
  CHARA_EMOTION_ROOT=DATA_ROOT+'emotion/charastand/';
  BG_DATA_ROOT=DATA_ROOT+'backgrounds/novel/';
  app.index=catalogs.active;
  app.controller.scene.assetCache.clear();
  buildCharacterRooms(catalogs.scanning?[]:catalogs.portraits);
  if(person&&!get(person))person='';
  el.storyCount.textContent=app.index.stories.length+' 个场景';
}

async function loadResources(meta){
  const prepared=await catalogs.prepare(meta.id);
  if(prepared.row){
    const {translation,cn,partial}=prepared.row;
    Object.assign(meta,{translation,cn,partial});
  }
  const emotions=prepared.emotions || EMOTION_KEYS;
  const [audio,parts,backgrounds]=await Promise.all([
    loadGlobalAudioSources(),
    Promise.all(emotions.map(async id=>{
      const item=await fetchJsonOptional(CHARA_EMOTION_ROOT+'parts/'+id+'/meta.json',null);
      return item?[normalizeAssetKey(id),item]:null;
    })),
    fetchJsonOptional(BG_DATA_ROOT+'index.json',{backgrounds:{}})
  ]);
  app.globalAudio=audio;
  app.emotionAssets=new Map(parts.filter(Boolean));
  app.backgroundAssets=new Map(Object.entries(backgrounds.backgrounds||{}).map(([key,item])=>[normalizeAssetKey(key),item]));
}

function buildCharacterRooms(characterEntries) {
  const characterMap = new Map();
  for (const entry of characterEntries) {
    if (!entry?.body) continue;
    const variantId = String(entry.id || '').trim();
    const baseId = characterBaseId(variantId);
    if (!baseId) continue;
    const existing = characterMap.get(baseId);
    if (!existing || variantId.toUpperCase().endsWith('G')) {
      characterMap.set(baseId, {
        id: baseId,
        assetId: variantId.toLowerCase(),
        name: characterDisplayName(baseId),
        bodyPath: `${CHARA_DATA_ROOT}${variantId.toLowerCase()}/Body.png`,
        facePath: `${CHARA_DATA_ROOT}${variantId.toLowerCase()}/faces/normal.png`,
        metaPath: `${CHARA_DATA_ROOT}${variantId.toLowerCase()}/meta.json`,
      });
    }
  }
  app.roomsByCharacter = new Map();
  for (const story of app.index.stories) {
    const baseId = storyCharacterId(story);
    if (!baseId) continue;
    if (!app.roomsByCharacter.has(baseId)) app.roomsByCharacter.set(baseId, []);
    app.roomsByCharacter.get(baseId).push(story);
    if (!characterMap.has(baseId)) {
      characterMap.set(baseId, {
        id: baseId,
        assetId: `${baseId}g`,
        name: characterDisplayName(baseId),
        bodyPath: `${CHARA_DATA_ROOT}${baseId}g/Body.png`,
        facePath: `${CHARA_DATA_ROOT}${baseId}g/faces/normal.png`,
        metaPath: `${CHARA_DATA_ROOT}${baseId}g/meta.json`,
      });
    }
  }
  app.characters = Array.from(characterMap.values())
    .map((character) => ({
      ...character,
      rooms: app.roomsByCharacter.get(character.id) || [],
    }))
    .filter((character) => character.rooms.length > 0)
    .sort((a, b) => a.id.localeCompare(b.id));
  for (const rooms of app.roomsByCharacter.values()) {
    rooms.sort((a, b) => String(a.id).localeCompare(String(b.id)));
  }
}

async function loadGlobalAudioSources() {
  const sources = [];
  for (const root of [DATA_ROOT]) {
    for (const audioIndex of ['audio/se/index.json', 'audio/BGM/index.json']) {
      const index = await fetchJsonOptional(`${root}${audioIndex}`, null);
      if (index?.cues) sources.push({ basePath: root, cues: index.cues });
    }
  }
  return { sources };
}

function editPlayerName() {
  settings();
}

function replacePlayerName(text) {
  return String(text || '').replace(/<user>/gi, app.playerName || '<user>');
}

function updateLanguageButtons() {
  const isCn = app.language !== 'ja';
  for (const button of [el.languageToggleBtn, el.roomLanguageToggleBtn]) {
    if (!button) continue;
    button.textContent = isCn ? '中文' : '日本語';
    button.title = isCn ? '当前为中文，点击切换日文' : '当前为日文，点击切换中文';
    button.setAttribute('aria-label', button.title);
  }
}

function toggleLanguage() {
 if(busy)return;
 app.language=prefs.language=app.language==='cn'?'ja':'cn';
 save();
 refreshLanguage();
}

function refreshLanguage(){
 updateLanguageButtons();
 for(const c of app.characters)c.name=characterDisplayName(c.id);
 if(!playing())return render();
 const script=app.script;
 if(!script?.bilingual)return;
 applyDialogue(script);
 syncTop();
 el.storyTitle.textContent=roomDisplayName(app.storyMeta);
 const model=app.controller.message;
 const line=script.messages.findLast(m=>m.index<=app.current);
 if(line && model.state.text){
   const {visible,voiceCue,shownAt}=model.state;
   model.show(line.speaker,line.message,voiceCue);
   model.state.shownAt=shownAt;
   if(!visible)model.setWindow(false,0);
 }
}

function applyDialogue(script){
 const cn=app.language==='cn';
 script.messages.forEach((m,i)=>{
   const line=script.bilingual[i];
   const speaker=cn?line.speakerCn:line.speaker;
   const message=cn?line.messageCn:line.message;
   for(const v of [m,script.commands[m.index]]){
     v.speaker=speaker;v.message=message;v.args[0]=speaker;v.args[1]=message;
   }
 });
}

async function loadStoryData(meta) {
 const root=meta.dataRoot,path=meta.path;
 const data=await fetchJson(root+path), script=data.scripts[0];
 const lines=await fetchJson(root+meta.id+'/lines.json');
 let jp=script.messages;
 const snapshot=meta.translation?await fetchJsonOptional('./locale/'+meta.id+'.json',null):null;
 const table=snapshot?.version===meta.translation?snapshot?.table:null;

 const names=app.index.speakerNames||{}, owner=nameEntry(meta);
 script.bilingual=jp.map(({speaker='',message=''},i)=>{

   const base=speaker.replace(/<[^<>]+>$/,'').trim();
   const translated=base && base===owner?.speakerJa?owner.speakerCn:names[base];
   const speakerCn=names[speaker] || (translated?speaker.replace(base,()=>translated):speaker);
   const text=table?.[message];
   const local=lines[i];
   const match=local?.original===message && local?.speaker===speaker;
   const messageCn=text?.trim()?text:match && local.text?.trim()?local.text:message;
   return {speaker,message,speakerCn:match && speakerCn===speaker && local.name ? local.name : speakerCn,messageCn};
 });
 applyDialogue(script);
 return {data,root,path};
}
async function loadStory(storyId, resume=-1) {
  const meta = app.index.stories.find((story) => story.id === storyId);
  if (!meta) return;
  const session=beginSeekSession();
  app.running=true;
  el.seek.disabled=true;
  showView('player');
  
  stopAuto();
 
  app.runToken += 1;
  app.asyncToken += 1;
  const currentAsyncToken = app.asyncToken; 

  if (app.controller) {
    app.controller.sound.stopAll();
    app.controller.live2d.stopLipSync();
    app.controller.async.reset();
    
  }
  app.storyMeta = meta;

  await loadResources(meta);
  if(session!==seekSession)return;
  const loaded = await loadStoryData(meta);
  if (session!==seekSession) return;
  const storyData = loaded.data;
  app.storyDataRoot = loaded.root;
  app.storyDataPath = loaded.path;

  if (currentAsyncToken !== app.asyncToken) {
    return; 
  }
  app.story = storyData;
  app.script = app.story.scripts[0] || { commands: [], messages: [] };
  app.current = -1;
  el.seek.max=Math.max(0,app.script.commands.length-1);
  el.seek.value=0;
  el.seek.disabled=!app.script.messages.length;
  paintSeek();
  app.labels = buildLabels(app.script.commands);
  
  const basePath = storyBasePath();
  app.controller.reset(app.story, basePath);
  app.controller.live2d.setMosaicEnabled(el.mosaicMode.checked);
  await app.controller.live2d.loadStory(app.story, basePath);
  if (currentAsyncToken !== app.asyncToken) {
    return; 
  }
  app.controller.sound.loadStory(app.story, basePath);
  
  el.storyTitle.textContent = roomDisplayName(meta);
  el.storyMeta.textContent=app.script.messages.length+' 句对白';
  const timeline=session.index=new DialogueIndex(app.script,app.controller);
  timeline.ready=timeline.build().catch(error=>{timeline.error=error;console.error(error)});
  session.loading=false;
  app.running=false;
  if (session.queued!=null) await jumpTo(session.queued);
  else if (resume>=0) await replayTo(resume,'resume');
  else await nextText();
}

function buildLabels(commands) {
  const labels = new Map();
  for (const command of commands) {
    if (String(command.command).toLowerCase() === ':label') {
      const label = command.label || String(command.rawCommand || '').replace(/^:/, '') || command.args?.[0];
      if (label) labels.set(String(label).toLowerCase(), command.index);
    }
  }
  return labels;
}

function storyBasePath(meta = app.storyMeta) {
  if (!meta) return MEDIA_ROOT;
  const root = meta.dataRoot;
  const path = meta.path;
  const slash = path.lastIndexOf('/');
  return `${root}${slash >= 0 ? path.slice(0, slash + 1) : ''}`;
}

let thumbCache = null;

function showView(view) {
  const normalized = view === 'player' ? 'player' : view === 'rooms' ? 'rooms' : 'characters';
  document.querySelector('.reader-shell')?.setAttribute('data-view', normalized);
  if (normalized !== 'player') closeSettingsPanel();
  if (normalized === 'player') {
    requestAnimationFrame(() => app.controller.live2d.fit());
  }
}

function stopPlayerSession() {
  clearSeekSession();
  stopFastForward(false);
  stopAuto();
  app.runToken += 1;
  app.asyncToken += 1;
  app.running = false;
  app.controller?.reset(null, '');
}

function toggleSettingsPanel() {
  el.settingsPanel.hidden = !el.settingsPanel.hidden;
}

function closeSettingsPanel() {
  if (el.settingsPanel) el.settingsPanel.hidden = true;
}

async function hydrateCharacterPortrait(card, character) {
  const wrap = card.querySelector('.character-portrait-wrap');
  const body = card.querySelector('.character-portrait-body');
  const face = card.querySelector('.character-portrait-face-image');
  try {
    const meta = await fetchJsonOptional(character.metaPath, null);
    if (!meta || !body || !face) return;
    applyPortraitRect(body, meta.bodyRect, 1024, 1600, 2048, 2048);
    showPortraitFace(face, meta, character.facePath);
  } catch (_) {
    wrap?.classList.add('missing');
  }
}

function applyPortraitRect(node, rect, fallbackWidth, fallbackHeight, rootWidth, rootHeight) {
  const size = rectSize(rect, fallbackWidth, fallbackHeight);
  const position = rectPosition(rect);
  const scale = rectScale(rect, 1);
  const pivot = rectPivot(rect);
  node.style.width = `${(size.x / rootWidth) * 100}%`;
  node.style.height = `${(size.y / rootHeight) * 100}%`;
  node.style.left = `${50 + (position.x / rootWidth) * 100}%`;
  node.style.top = `${50 - (position.y / rootHeight) * 100}%`;
  node.style.transform = `translate(${-pivot.x * 100}%, ${-(1 - pivot.y) * 100}%) scale(${scale.x}, ${scale.y})`;
}

// The face is a child of the scaled body in cards and in the story layer.
function showPortraitFace(node, asset, src, fallback = '') {
  if (node.dataset.src === src) return;
  node.dataset.src = src;
  node.style.visibility = 'hidden';
  node.hidden = !src;
  if (!src) {
    node.onload = node.onerror = null;
    node.removeAttribute('src');
    return;
  }
  const body = rectSize(asset.bodyRect, 1024, 1600);
  const face = rectSize(asset.faceContentRect, 256, 256);
  const pos = rectPosition(asset.faceContentRect);
  node.style.width = (face.x / body.x * 100) + '%';
  node.style.height = (face.y / body.y * 100) + '%';
  node.style.left = (50 + pos.x / body.x * 100) + '%';
  node.style.top = (50 - pos.y / body.y * 100) + '%';
  const reject = () => {
    if (fallback && fallback !== node.getAttribute('src')) node.src = fallback;
    else node.style.visibility = 'hidden';
  };
  node.onerror = reject;
  node.onload = () => {
    // Do not stretch trimmed pixels over the original transparent canvas.
    if (node.naturalWidth < Math.round(face.x) || node.naturalHeight < Math.round(face.y)) {
      reject();
      return;
    }
    node.style.visibility = 'visible';
  };
  node.src = src;
}

function characterBaseId(value) {
  const match = String(value || '').trim().match(/^(\d{6})\d{3}/);
  return match ? `${match[1]}000` : '';
}

function storyCharacterId(story) {
  return characterBaseId(story?.id);
}

function characterDisplayName(baseId) {
  return app.index.characterNames?.[baseId.slice(0,6)]?.[app.language] || `角色 ${baseId}`;
}

function roomDisplayName(story) {
  return story ? displayName(story)+' · '+story.id : '';
}

async function nextText() {
  if (app.running || !app.script || !seekSession) return;
  if(app.current>=app.script.commands.length-1)return finishScene();
  completeCurrentMessagePause();
  app.running = true;
  const token = app.runToken;
  
  try {
    while (app.current + 1 < app.script.commands.length && token === app.runToken) {
      const nextIndex = app.current + 1; 
      
      const result = await executeAt(nextIndex, token, false);
      if (token !== app.runToken) {
        return; 
      }
      if (result?.jumpIndex != null) {
        app.current = result.jumpIndex - 1;
        continue;
      }
      if (result?.pauseOnText) break;
    }
  } finally {
    if (token === app.runToken) {
      app.running = false;
      updatePosition();
      queueAuto();
    }
  }
}

async function stepCommand() {
  if (app.running || !app.script || app.current + 1 >= app.script.commands.length) return;
  completeCurrentMessagePause();
  app.running = true;
  const token = ++app.runToken;
  try {
    await executeAt(app.current + 1, token, false);
  } finally {
    app.running = false;
    updatePosition();
    queueAuto();
  }
}

async function executeAt(index, token, replaying, replayTargetIndex = -1) {
  const command = app.script.commands[index];
  app.current = index;
  const context = new NovelContext(app, app.controller, token, replaying, replayTargetIndex);
  const result = await app.registry.execute(context, command);
  if (token!==app.runToken) return;
  app.controller.scene.render();
  if(!replaying) updatePosition();

  return result;
}

async function replayStoryForTest(storyId) {
  await loadStory(storyId);
  stopAuto();
  const token = ++app.runToken;
  app.asyncToken += 1;
  app.running=true;
  const basePath = storyBasePath();
  app.controller.reset(app.story, basePath);
  await app.controller.live2d.loadStory(app.story, basePath);
  app.controller.sound.loadStory(app.story, basePath);
  app.current = -1;
  for (let i = 0; i < app.script.commands.length; i += 1) {
    const result = await executeAt(i, token, true, app.script.commands.length - 1);
    if (result?.jumpIndex != null && result.jumpIndex >= 0 && result.jumpIndex < app.script.commands.length) {
      app.current = result.jumpIndex;
    }
  }
  return {
    storyId: app.story.id,
    commands: app.script.commands.length,
    current: app.current,
    registry: commandRegistrySnapshot(),
  };
}

async function executeCommandForTest(commandName, args = [], replaying = true) {
  const token = ++app.runToken;
  const command = { index: 0, command: commandName, rawCommand: commandName, args };
  return app.registry.execute(new NovelContext(app, app.controller, token, replaying), command);
}

function commandRegistrySnapshot() {
  return Array.from(app.registry.commands.keys()).sort();
}

function exposeManualReader() {
  window.manualReader = {
    app,
    loadStory,
    nextText,
    stepCommand,
    replayTo,
    replayStoryForTest,
    executeCommandForTest,
    commandRegistrySnapshot,
  };
}

function updatePosition() {
  if (el.seek.matches(':active')) { recordPosition(); return; }
  el.seek.value = Math.max(0, app.current);
  paintSeek();
  el.position.textContent = `${Math.max(0, app.current + 1)} / ${app.script?.commands.length || 0}`;
  recordPosition();
}
function updateInspectors(){}
function toggleAuto() {
  app.auto = !app.auto;
  el.autoBtn.classList.toggle('active', app.auto);
  queueAuto();
}

function handleFastForwardKeyDown(event) {
  if (event.key !== 'Control' || event.repeat || app.fastForward) return;
  const target = event.target;
  if (target instanceof Element && target.closest('input, select, textarea, [contenteditable="true"]')) return;
  if (document.querySelector('.reader-shell')?.dataset.view !== 'player') return;
  startFastForward();
}

function handleFastForwardKeyUp(event) {
  if (event.key === 'Control') stopFastForward();
}

function startFastForward() {
  if (app.fastForward || !app.script || seekSession?.loading || seekSession?.target!=null) return;
  app.fastForward = true;
  app.fastForwardGeneration += 1;
  if (app.autoTimer) clearTimeout(app.autoTimer);
  app.autoTimer = null;
  document.querySelector('.reader-shell')?.classList.add('fast-forwarding');
  runFastForward(app.fastForwardGeneration);
}

function stopFastForward(resumeAuto = true) {
  if (!app.fastForward) return;
  app.fastForward = false;
  app.fastForwardGeneration += 1;
  document.querySelector('.reader-shell')?.classList.remove('fast-forwarding');
  if (resumeAuto && app.auto) queueAuto();
}

async function runFastForward(generation) {
  while (app.fastForward && generation === app.fastForwardGeneration) {
    if (!app.running) {
      if (!app.script || app.current + 1 >= app.script.commands.length) {
        stopFastForward();
        return;
      }
      await nextText();
    }
    await new Promise((resolve) => setTimeout(resolve, 35));
  }
}

function stopAuto() {
  app.auto = false;
  el.autoBtn.classList.remove('active');
  if (app.autoTimer) clearTimeout(app.autoTimer);
  app.autoTimer = null;
}

function completeCurrentMessagePause() {
  const command = app.script?.commands?.[app.current];
  if (!command || !isTextPauseCommand(command.command)) return;
  // 保留上一句语音，直到下一条语音播放时由同一声道替换。
  app.controller.live2d.stopLipSync();
}

function queueAuto() {
  if (app.autoTimer) clearTimeout(app.autoTimer);
  if (!app.auto || app.running || app.fastForward || $('#modal').open || el.seek.matches(':active')) return;
  const state = app.controller.message.state;
  const text = state.text || '';
  const textMs = clamp(1600 + text.length * 55, 2200, 12000);
  const shownAt = state.shownAt || performance.now();
  const textRemainingMs = Math.max(0, textMs - (performance.now() - shownAt));
  const voiceCue = state.voiceCue || '';
  const voiceDurationMs = voiceCue ? Math.max(0, app.controller.sound.cueDuration(voiceCue) * 1000) : 0;
  const voiceEstimatedRemainingMs = voiceDurationMs > 0
    ? Math.max(0, voiceDurationMs - (performance.now() - shownAt))
    : 0;
  if (voiceCue && app.controller.sound.isVoicePendingOrPlaying()) {
    const playingRemainingMs = app.controller.sound.remainingVoiceMs();
    const remainingMs = Math.max(textRemainingMs, voiceEstimatedRemainingMs, playingRemainingMs);
    app.autoTimer = setTimeout(queueAuto, Math.max(AUTO_CHECK_MS, Math.min(remainingMs || AUTO_CHECK_MS, 500)));
    return;
  }
  const endedAt = voiceCue ? app.controller.sound.voiceEndedAt(voiceCue) : 0;
  const afterVoiceRemainingMs = endedAt ? Math.max(0, AUTO_AFTER_VOICE_MS - (performance.now() - endedAt)) : 0;
  const waitMs = Math.max(textRemainingMs, voiceEstimatedRemainingMs, afterVoiceRemainingMs);
  app.autoTimer = setTimeout(() => {
    if (!app.auto || app.running) {
      queueAuto();
      return;
    }
    if (voiceCue && app.controller.sound.isVoicePendingOrPlaying()) {
      queueAuto();
      return;
    }
    nextText();
  }, waitMs > 0 ? Math.max(AUTO_CHECK_MS, waitMs) : 0);
}

function switchTab(name) {
  document.querySelectorAll('.tab').forEach((tab) => tab.classList.toggle('active', tab.dataset.tab === name));
  document.querySelectorAll('.tab-panel').forEach((panel) => panel.classList.toggle('active', panel.id === `${name}Tab`));
}

class NovelContext {
  constructor(player, models, token, replaying, replayTargetIndex = -1) {
    this.player = player;
    this.models = models;
    this.token = token;
    this.asyncToken = player.asyncToken;
    this.replaying = replaying;
    this.replayTargetIndex = replayTargetIndex;
  }

  isReplayTarget(command) {
    return this.replaying && Number(command?.index) === Number(this.replayTargetIndex);
  }
}

class NovelArguments {
  constructor(command) {
    this.command = command;
    this.args = command.args || [];
  }

  string(index, fallback = '') {
    const value = this.args[index - 1];
    return value == null || value === '' ? fallback : String(value);
  }

  float(index, fallback = 0) {
    const value = Number.parseFloat(this.args[index - 1]);
    return Number.isFinite(value) ? value : fallback;
  }

  int(index, fallback = 0) {
    const value = Number.parseInt(this.args[index - 1], 10);
    return Number.isFinite(value) ? value : fallback;
  }

  on(index, fallback = true) {
    return parseOnOff(this.args[index - 1], fallback);
  }
}

class NovelModelController {
  constructor() {
    this.message = new NovelModelMessage();
    this.sound = new NovelModelSound();
    this.live2d = new NovelModelLive2D();
    this.screen = new NovelModelScreen();
    this.scene = new NovelModelScene();
    this.async = new NovelModelAsync();
  }

  reset(story, basePath) {
    this.message.reset();
    this.sound.stopAll();
    this.live2d.reset();
    this.screen.reset();
    this.scene.reset();
    this.async.reset();
    this.story = story;
    this.basePath = basePath;
  }
}

class NovelModelMessage {
  constructor() {
    this.reset();
  }

  reset() {
    this.state = { speaker: '', text: '', voiceCue: '', visible: true, shownAt: performance.now() };
    el.speaker.textContent = '';
    el.message.textContent = '';
    el.messageBox.classList.remove('thought-message');
    el.messageBox.style.opacity = '1';
  }

  show(speaker, text, voiceCue = '') {
    const resolvedSpeaker = replacePlayerName(speaker);
    const resolvedText = replacePlayerName(text);
    this.state = { speaker: resolvedSpeaker, text: resolvedText, voiceCue, visible: true, shownAt: performance.now() };
    el.speaker.textContent = resolvedSpeaker || '';
    el.message.innerHTML = escapeHtml(resolvedText || '').replace(/&lt;br&gt;/g, '<br>');
    el.messageBox.classList.toggle('thought-message', isThoughtMessage(resolvedText));
    el.messageBox.style.opacity = '1';
  }

  setWindow(visible, seconds) {
    this.state.visible = visible;
    el.messageBox.style.transitionDuration = `${Math.max(0, seconds) * 1000}ms`;
    el.messageBox.style.opacity = visible ? '1' : '0';
  }
}

class NovelModelScreen {
  constructor() {
    this.crossFadeSnapshot = null;
    this.crossFadeTimer = 0;
    this.transitionSnapshot = null;
    this.transitionTimer = 0;
  }

  reset() {
    this.state = { fade: null, blur: null, linework: null, colorFade: null, screenEffects: {} };
    el.fadeLayer.style.opacity = '0';
    el.fadeLayer.style.transitionDuration = '0ms';
    el.fadeLayer.style.background = '#000';
    el.screenEffectLayer.style.opacity = '0';
    el.screenEffectLayer.style.transitionDuration = '0ms';
    el.screenEffectLayer.style.background = 'rgba(0,0,0,0)';
    el.screenEffectLayer.style.filter = '';
    el.screenEffectLayer.dataset.effects = '';
    el.stage.classList.remove('background-blur-active');
    this.clearCrossFade();
    this.clearTransitionCrossFade();
    for (const layer of [el.bgLayer, el.live2dCanvas, el.mosaicLayer, el.fallbackTexture, el.sceneLayer]) {
      layer.style.transition = '';
      layer.style.filter = '';
    }
  }

  fade(direction, color, seconds) {
    const out = String(direction || '').toLowerCase() === 'out';
    this.state.fade = { direction, color, seconds };
    el.fadeLayer.style.background = cssColor(color || 'black');
    el.fadeLayer.style.transitionDuration = `${Math.max(0, seconds) * 1000}ms`;
    requestAnimationFrame(() => {
      el.fadeLayer.style.opacity = out ? '1' : '0';
    });
  }

  captureCrossFade() {
    this.crossFadeSnapshot = buildTransitionSnapshot();
    this.state.crossFadeCapture = { capturedAt: performance.now() };
  }

  crossFade(seconds, endX = 0, endY = 0, endScaleX = 1, endScaleY = 1) {
    const duration = Math.max(0, Number(seconds) || 0);
    const snapshot = this.crossFadeSnapshot || buildTransitionSnapshot();
    const rect = el.stage.getBoundingClientRect();
    const unitScale = Math.max(0.01, (rect.height || 1) / 2048);
    const tx = (Number(endX) || 0) * unitScale;
    const ty = -(Number(endY) || 0) * unitScale;
    const sx = Number.isFinite(Number(endScaleX)) ? Number(endScaleX) : 1;
    const sy = Number.isFinite(Number(endScaleY)) ? Number(endScaleY) : 1;
    this.state.crossFade = { seconds: duration, endX, endY, endScaleX: sx, endScaleY: sy };
    if (this.crossFadeTimer) clearTimeout(this.crossFadeTimer);
    if (this.transitionTimer) {
      clearTimeout(this.transitionTimer);
      this.transitionTimer = 0;
    }
    this.state.transition = null;
    el.transitionLayer.replaceChildren(snapshot);
    el.transitionLayer.dataset.effect = 'crossfade';
    el.transitionLayer.style.display = 'block';
    el.transitionLayer.style.opacity = '1';
    el.transitionLayer.style.transformOrigin = '50% 50%';
    el.transitionLayer.style.transform = 'translate(0px, 0px) scale(1, 1)';
    el.transitionLayer.style.transitionProperty = 'opacity, transform';
    el.transitionLayer.style.transitionTimingFunction = 'linear';
    el.transitionLayer.style.transitionDuration = '0ms';

    if (duration <= 0) {
      el.transitionLayer.style.transform = `translate(${tx}px, ${ty}px) scale(${sx}, ${sy})`;
      this.clearCrossFade();
      return;
    }

    requestAnimationFrame(() => {
      el.transitionLayer.style.transitionDuration = `${duration * 1000}ms`;
      el.transitionLayer.style.opacity = '0';
      el.transitionLayer.style.transform = `translate(${tx}px, ${ty}px) scale(${sx}, ${sy})`;
    });
    this.crossFadeTimer = setTimeout(() => this.clearCrossFade(), (duration * 1000) + 80);
  }

  clearCrossFade() {
    this.state.crossFade = null;
    if (this.crossFadeTimer) {
      clearTimeout(this.crossFadeTimer);
      this.crossFadeTimer = 0;
    }
    if (el.transitionLayer.dataset.effect === 'crossfade') {
      el.transitionLayer.replaceChildren();
      el.transitionLayer.style.display = 'none';
      el.transitionLayer.style.opacity = '0';
      el.transitionLayer.style.transform = '';
      el.transitionLayer.style.transformOrigin = '';
      el.transitionLayer.style.transitionDuration = '0ms';
      el.transitionLayer.style.transitionProperty = 'opacity';
      el.transitionLayer.dataset.effect = '';
    }
  }

  colorFade(seconds, r, g, b, fromAlpha, toAlpha) {
    const duration = Math.max(0, Number(seconds) || 0);
    const color = rgbaByte(r, g, b, 1);
    this.state.colorFade = { seconds: duration, r, g, b, fromAlpha, toAlpha };
    el.screenEffectLayer.style.background = color;
    el.screenEffectLayer.style.filter = el.screenEffectLayer.style.filter || '';
    el.screenEffectLayer.style.transitionDuration = '0ms';
    el.screenEffectLayer.style.opacity = String(byteToUnit(fromAlpha));
    requestAnimationFrame(() => {
      el.screenEffectLayer.style.transitionDuration = `${duration * 1000}ms`;
      el.screenEffectLayer.style.opacity = String(byteToUnit(toAlpha));
    });
  }

  screenEffect(effect, on, seconds, value) {
    const key = normalizeAssetKey(effect);
    if (!key) return;
    this.state.screenEffects[key] = { effect, on, seconds, value };
    const duration = Math.max(0, Number(seconds) || 0);
    el.screenEffectLayer.style.transitionDuration = `${duration * 1000}ms`;
    const active = Object.values(this.state.screenEffects).filter((item) => item.on);
    el.screenEffectLayer.dataset.effects = active.map((item) => item.effect).join(',');
    const filters = active.map((item) => screenEffectFilter(item.effect, item.value)).filter(Boolean);
    el.screenEffectLayer.style.filter = filters.join(' ');
    if (!active.length && !this.state.colorFade) el.screenEffectLayer.style.opacity = '0';
  }

  captureTransitionCrossFade() {
    this.transitionSnapshot = buildTransitionSnapshot();
    this.state.transitionCapture = { capturedAt: performance.now() };
  }

  transitionCrossFade(transitionName, seconds) {
    const duration = Math.max(0, Number(seconds) || 0);
    const snapshot = this.transitionSnapshot || buildTransitionSnapshot();
    this.state.transition = { name: transitionName || '', seconds: duration };
    if (this.transitionTimer) clearTimeout(this.transitionTimer);
    if (this.crossFadeTimer) {
      clearTimeout(this.crossFadeTimer);
      this.crossFadeTimer = 0;
    }
    this.state.crossFade = null;
    el.transitionLayer.replaceChildren(snapshot);
    el.transitionLayer.dataset.effect = 'transition-crossfade';
    el.transitionLayer.style.display = 'block';
    el.transitionLayer.style.opacity = '1';
    el.transitionLayer.style.transform = '';
    el.transitionLayer.style.transformOrigin = '';
    el.transitionLayer.style.transitionProperty = 'opacity';
    el.transitionLayer.style.transitionTimingFunction = 'linear';
    el.transitionLayer.style.transitionDuration = '0ms';

    if (duration <= 0) {
      this.clearTransitionCrossFade();
      return;
    }

    requestAnimationFrame(() => {
      el.transitionLayer.style.transitionDuration = `${duration * 1000}ms`;
      el.transitionLayer.style.opacity = '0';
    });
    this.transitionTimer = setTimeout(() => this.clearTransitionCrossFade(), (duration * 1000) + 80);
  }

  transitionFade(ruleName, direction, colorName, seconds) {
    const duration = Math.max(0, Number(seconds) || 0);
    const fadeIn = normalizeAssetKey(direction) === 'in';
    const white = normalizeAssetKey(colorName) === 'white';
    const color = white ? '#fff' : '#000';
    this.state.transitionFade = { ruleName: ruleName || '', direction, colorName, seconds: duration };
    el.fadeLayer.style.background = color;
    el.fadeLayer.style.transitionDuration = '0ms';
    if (fadeIn) el.fadeLayer.style.opacity = '1';
    requestAnimationFrame(() => {
      el.fadeLayer.style.transitionDuration = `${duration * 1000}ms`;
      el.fadeLayer.style.opacity = fadeIn ? '0' : '1';
    });
    if (fadeIn && duration > 0) {
      window.setTimeout(() => {
        if (this.state.transitionFade?.ruleName === (ruleName || '') && normalizeAssetKey(this.state.transitionFade.direction) === 'in') {
          el.fadeLayer.style.transitionDuration = '0ms';
          el.fadeLayer.style.opacity = '0';
        }
      }, (duration * 1000) + 80);
    }
  }

  clearTransitionCrossFade() {
    if (this.transitionTimer) clearTimeout(this.transitionTimer);
    this.transitionTimer = 0;
    this.state.transition = null;
    this.transitionSnapshot = null;
    if (el.transitionLayer.dataset.effect !== 'transition-crossfade') return;
    el.transitionLayer.replaceChildren();
    el.transitionLayer.style.display = 'none';
    el.transitionLayer.style.opacity = '0';
    el.transitionLayer.style.transform = '';
    el.transitionLayer.style.transformOrigin = '';
    el.transitionLayer.style.transitionProperty = 'opacity';
    el.transitionLayer.style.transitionDuration = '0ms';
    el.transitionLayer.dataset.effect = '';
  }

  clearSkipArtifacts() {
    this.state.linework = null;
    this.clearCrossFade();
    this.clearTransitionCrossFade();
  }

  blur(on, target, seconds) {
    const normalizedTarget = normalizeAssetKey(target || 'SCREEN');
    const layers = screenBlurTargetLayers(normalizedTarget);
    this.state.blur = { on, target: target || '', seconds };
    for (const layer of layers) {
      layer.style.transition = `filter ${Math.max(0, seconds) * 1000}ms linear`;
      layer.style.filter = on ? 'blur(5px)' : '';
    }
    el.stage.classList.toggle('background-blur-active', on && layers.includes(el.bgLayer));
    app.models?.scene?.applyLayerTransforms();
  }
}

class NovelModelScene {
  constructor(detached=false) {
    this.detached=detached;
    this.assetCache = new Map();
    this.reset();
  }

  reset() {
    this.state = {
      characters: {},
      objects: {},
      prefabs: {},
      backgrounds: {},
      subimages: {},
      stills: {},
      background: null,
      backgroundTransform: { x: 0, y: 0, scaleX: 1, scaleY: 1, seconds: 0, easing: 'linear' },
      backgroundColor: { r: 0, g: 0, b: 0, alpha: 0, seconds: 0 },
      camera: { x: 0, y: 0, zoom: 1, seconds: 0, easing: 'linear' },
    };
    if (this.detached) return;
    el.sceneLayer.replaceChildren();
    this.clearBackground();
    this.applyLayerTransforms();
  }

  target(bucketName, tag) {
    const bucket = this.state[bucketName];
    const key = tag || 'default';
    bucket[key] = bucket[key] || {
      tag: key,
      visible: false,
      deleted: false,
      alpha: 0,
      x: 0,
      y: 0,
      charaHeight: 0,
      scale: 1,
      transitionSeconds: 0,
      easing: 'linear',
      rotation: 0,
      priority: 0,
      layer: '',
      frontBack: '',
    };
    return bucket[key];
  }

  async loadCharacter(tag, characterId, displayName) {
    const target = this.target('characters', tag);
    const id = String(characterId || '').toUpperCase();
    target.kind = 'character';
    target.characterId = id;
    target.displayName = displayName || '';
    target.assetBase = `${CHARA_DATA_ROOT}${id.toLowerCase()}/`;
    target.asset = await this.loadCharacterAsset(id);
    target.loaded = !!target.asset?.files?.body;
    target.deleted = false;
    target.visible = target.visible === true;
    target.alpha = Number.isFinite(target.alpha) ? target.alpha : 0;
    target.baseFace = target.baseFace || 'normal';
    target.eyeClosed = !!target.eyeClosed;
    target.transitionSeconds = 0;
    return target;
  }

  async loadCharacterAsset(characterId) {
    const key = String(characterId || '').toLowerCase();
    if (!key) return null;
    if (!this.assetCache.has(key)) {
      this.assetCache.set(key, fetchJson(`${CHARA_DATA_ROOT}${key}/meta.json`).catch((error) => {
        setStatus(`chara asset missing: ${characterId} (${error.message})`, true);
        return null;
      }));
    }
    return this.assetCache.get(key);
  }

  faceCharacter(tag, faceName) {
    const target = this.target('characters', tag);
    const normalized = normalizeCharaFace(faceName);
    target.lastFaceCommand = faceName;
    target.transitionSeconds = 0;
    if (normalized === 'closed') {
      target.eyeClosed = true;
      return;
    }
    if (normalized === 'eyeopen') {
      target.eyeClosed = false;
      return;
    }
    target.baseFace = normalized || 'normal';
  }

  poseCharacter(tag, pose) {
    const target = this.target('characters', tag);
    target.pose = Number(pose) || 0;
  }

  moveCharacter(tag, moveType, parameter, value, seconds) {
    const target = this.target('characters', tag);
    const resolved = resolveCharaMoveParameter(parameter, value, target);
    const move = resolveCharaMoveValue(moveType, resolved.value, resolved.axis === 'x' ? target.x : target.y);
    if (resolved.axis === 'x') target.x = move.value;
    if (resolved.axis === 'y') target.y = move.value;
    target.moveType = String(moveType || 'Set');
    target.moveParameter = String(parameter || '');
    target.transitionSeconds = move.instant ? 0 : Math.max(0, Number(seconds) || 0);
    target.easing = charaMoveEasing(moveType);
  }

  scaleCharacter(tag, scale, seconds) {
    const target = this.target('characters', tag);
    target.scale = clamp(Number(scale) || 1, 0.05, 5);
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
    target.easing = 'ease-out';
  }

  showCharacter(tag, seconds, alpha = 1) {
    const target = this.target('characters', tag);
    const value = Number(alpha);
    target.focus = true;
    target.visible = true;
    target.deleted = false;
    target.alpha = clamp(Number.isFinite(value) ? value : 1, 0, 1);
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
    target.easing = 'linear';
  }

  hideCharacter(tag, seconds) {
    const target = this.target('characters', tag);
    target.visible = false;
    target.alpha = 0;
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
    target.easing = 'linear';
  }

  deleteCharacter(tag) {
    const target = this.target('characters', tag);
    target.deleted = true;
    target.visible = false;
    target.alpha = 0;
  }

  emotionCharacter(tag, emotionName) {
    const target = this.target('characters', tag);
    target.emotion = normalizeAssetKey(emotionName);
    target.emotionRaw = emotionName || '';
    target.emotionNonce = (target.emotionNonce || 0) + 1;
    target.emotionStartedAt = performance.now();
    target.emotionDurationSeconds = emotionDurationSeconds(target.emotion);
    return target.emotionDurationSeconds;
  }

  clearEmotion(tag) {
    const target = this.target('characters', tag);
    target.emotion = '';
    target.emotionRaw = '';
    target.emotionDurationSeconds = 0;
  }

  focusAllCharacters() {
    this.setAllCharacterFocus(true);
  }

  setAllCharacterFocus(focused) {
    for (const item of Object.values(this.state.characters)) item.focus = !!focused;
  }

  focusCharacter(tag, focused) {
    const target = this.target('characters', tag);
    target.focus = !!focused;
  }

  maskCharacter(tag, start, end, seconds) {
    const target = this.target('characters', tag);
    target.mask = { start: Number(start) || 0, end: Number(end) || 0, seconds: Math.max(0, Number(seconds) || 0) };
    target.transitionSeconds = target.mask.seconds;
  }

  itemCharacter(tag, itemNo, alpha, beforeAlpha, seconds) {
    const target = this.target('characters', tag);
    target.item = {
      itemNo: Number(itemNo) || 0,
      alpha: Number(alpha) || 0,
      beforeAlpha: Number(beforeAlpha) || 0,
      seconds: Math.max(0, Number(seconds) || 0),
    };
    target.transitionSeconds = target.item.seconds;
  }

  setDefaultCharacterColor() {
    for (const item of Object.values(this.state.characters)) {
      item.color = null;
      item.focus = true;
    }
  }

  reactCharacter(tag, reactionName, seconds) {
    const target = this.target('characters', tag);
    target.reaction = normalizeAssetKey(reactionName);
    target.reactionSeconds = Math.max(0, Number(seconds) || 0);
    target.reactionNonce = (target.reactionNonce || 0) + 1;
  }

  setBackgroundColor(r, g, b, alpha, seconds) {
    this.state.backgroundColor = { r, g, b, alpha, seconds: Math.max(0, Number(seconds) || 0) };
    el.bgLayer.style.transition = `background-color ${this.state.backgroundColor.seconds * 1000}ms linear`;
    el.bgLayer.style.backgroundColor = rgbaByte(r, g, b, alpha);
  }

  setBackground(backgroundName, applyCharaColor = true) {
    const key = normalizeAssetKey(backgroundName);
    if (!key) return;
    this.state.background = { name: key, rawName: backgroundName, applyCharaColor };
    el.stage.dataset.background = key;
    el.bgLayer.dataset.background = key;
    el.bgLayer.style.opacity = '1';
    el.bgLayer.style.backgroundImage = `url("${BG_DATA_ROOT}${key}.png")`;
    this.verifyBackgroundImage(key);
  }

  clearBackground() {
    el.stage.dataset.background = '';
    el.bgLayer.dataset.background = '';
    el.bgLayer.style.opacity = '0';
    el.bgLayer.style.backgroundImage = '';
    el.bgLayer.style.filter = '';
    el.bgLayer.style.backgroundColor = 'rgba(0,0,0,0)';
  }

  moveCamera(easing, axis, value, seconds) {
    const moveType = normalizeCharaMoveType(easing);
    const key = normalizeAssetKey(axis);
    const nextValue = Number(value) || 0;
    this.state.camera.seconds = Math.max(0, Number(seconds) || 0);
    this.state.camera.easing = easingToCss(easing);
    const applyAxis = (axisName) => {
      const current = Number(this.state.camera[axisName]) || 0;
      this.state.camera[axisName] = moveType === 'add' ? current + nextValue : nextValue;
    };
    if (['x', 'horizontal', 'left', 'right'].includes(key)) applyAxis('x');
    else if (['y', 'vertical', 'up', 'down', 'top', 'bottom'].includes(key)) applyAxis('y');
    else {
      applyAxis('x');
      applyAxis('y');
    }
    this.applyLayerTransforms();
  }

  zoomCamera(zoom, seconds, easing) {
    const moveType = normalizeCharaMoveType(easing);
    const value = Number(zoom) || 1;
    const current = Number(this.state.camera.zoom) || 1;
    this.state.camera.zoom = clamp(moveType === 'add' ? current + value : value, 0.05, 8);
    this.state.camera.seconds = Math.max(0, Number(seconds) || 0);
    this.state.camera.easing = easingToCss(easing);
    this.applyLayerTransforms();
  }

  moveTarget(targetType, tag, seconds, x, y, easing) {
    const type = normalizeTargetType(targetType);
    const duration = Math.max(0, Number(seconds) || 0);
    const tx = Number(x) || 0;
    const ty = Number(y) || 0;
    const cssEasing = easingToCss(easing);
    if (type === 'back') {
      this.state.backgroundTransform.x = -tx;
      this.state.backgroundTransform.y = ty;
      this.state.backgroundTransform.seconds = duration;
      this.state.backgroundTransform.easing = cssEasing;
      this.applyLayerTransforms();
      return;
    }
    const item = this.sceneTargetForType(type, tag);
    item.x = tx;
    item.y = ty;
    item.transitionSeconds = duration;
    item.easing = cssEasing;
    item.visible = true;
  }

  scaleTarget(targetType, tag, seconds, scaleX, scaleY, easing) {
    const type = normalizeTargetType(targetType);
    const duration = Math.max(0, Number(seconds) || 0);
    const sx = Number.isFinite(Number(scaleX)) ? Number(scaleX) : 1;
    const sy = Number.isFinite(Number(scaleY)) ? Number(scaleY) : sx;
    const cssEasing = easingToCss(easing);
    if (type === 'back') {
      this.state.backgroundTransform.scaleX = sx;
      this.state.backgroundTransform.scaleY = sy;
      this.state.backgroundTransform.seconds = duration;
      this.state.backgroundTransform.easing = cssEasing;
      this.applyLayerTransforms();
      return;
    }
    const item = this.sceneTargetForType(type, tag);
    item.scaleX = sx;
    item.scaleY = sy;
    item.scale = sx;
    item.transitionSeconds = duration;
    item.easing = cssEasing;
    item.visible = true;
  }

  colorCharacter(tag, seconds, r, g, b, alpha) {
    const target = this.target('characters', tag);
    target.color = { r, g, b, alpha };
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
  }

  createSubImage(asset, tag, alpha, layer, layerId, layerPosTag, layerTargetObject) {
    const target = this.target('subimages', tag || asset || 'subimage');
    const assetText = String(asset || '');
    const imageInfo = resolveSceneAssetInfo(assetText);
    target.kind = 'subimage';
    target.asset = assetText;
    target.visible = true;
    target.deleted = false;
    target.x = 0;
    target.y = 0;
    target.scale = 1;
    target.scaleX = 1;
    target.scaleY = 1;
    target.layer = layer || '';
    target.layerId = Number(layerId) || 0;
    target.layerPosTag = layerPosTag || '';
    target.layerTargetObject = layerTargetObject || '';
    target.priority = Number(layerId) || target.priority || 0;
    target.alpha = normalizeAlpha(alpha);
    target.imageSrc = imageInfo.src;
    target.assetWidth = imageInfo.width;
    target.assetHeight = imageInfo.height;
    target.fullFrame = imageInfo.fullFrame;
  }

  fadeSubImage(tag, fromAlpha, toAlpha, seconds) {
    const target = this.target('subimages', tag);
    target.visible = true;
    target.deleted = false;
    target.alpha = normalizeAlpha(fromAlpha);
    target.transitionSeconds = 0;
    this.render();
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
    const finalAlpha = normalizeAlpha(toAlpha);
    target.alpha = finalAlpha;
    if (finalAlpha <= 0) {
      window.setTimeout(() => {
        if (target.alpha <= 0 && !target.deleted) {
          target.visible = false;
          this.render();
        }
      }, target.transitionSeconds * 1000);
    }
  }

  deleteSubImage(tag) {
    const target = this.target('subimages', tag);
    target.deleted = true;
    target.visible = false;
    target.alpha = 0;
  }

  loadStill(tag, asset) {
    const target = this.target('stills', tag || asset || 'still');
    const assetText = String(asset || '');
    const imageInfo = resolveSceneAssetInfo(assetText);
    target.kind = 'still';
    target.asset = assetText;
    target.deleted = false;
    target.visible = false;
    target.alpha = 0;
    target.x = 0;
    target.y = 0;
    target.scale = 1;
    target.priority = 30;
    target.stillIndex = 1;
    target.imageSrc = imageInfo.src;
    target.assetWidth = imageInfo.width;
    target.assetHeight = imageInfo.height;
    target.fullFrame = true;
  }

  changeStill(tag, index) {
    const target = this.target('stills', tag);
    target.kind = 'still';
    target.stillIndex = Number.isFinite(Number(index)) ? Math.trunc(Number(index)) : 1;
    if (!target.asset) target.asset = tag || 'still';
    if (!target.imageSrc) {
      const imageInfo = resolveSceneAssetInfo(target.asset);
      target.imageSrc = imageInfo.src;
      target.assetWidth = imageInfo.width;
      target.assetHeight = imageInfo.height;
      target.fullFrame = true;
    }
  }

  fadeStill(tag, visible, seconds) {
    const target = this.target('stills', tag);
    target.kind = 'still';
    target.deleted = false;
    target.visible = true;
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
    target.alpha = visible ? 1 : 0;
    if (!visible) {
      window.setTimeout(() => {
        if (target.alpha === 0) {
          target.visible = false;
          this.render();
        }
      }, target.transitionSeconds * 1000);
    }
  }

  deleteStill(tag) {
    const target = this.target('stills', tag);
    target.deleted = true;
    target.visible = false;
    target.alpha = 0;
  }

  loadPrefabUi(tag, asset, targetType, x, layer, option) {
    const target = this.target('prefabs', tag || asset || 'prefab');
    target.kind = 'prefab';
    target.asset = asset || '';
    target.targetType = targetType || '';
    target.x = Number(x) || 0;
    target.y = 0;
    target.layer = layer || '';
    target.option = option || '';
    target.visible = false;
    target.alpha = 0;
  }

  loadPrefab(tag, asset, targetType, x, layer, option) {
    const target = this.target('prefabs', tag || asset || 'prefab');
    target.kind = 'prefab';
    target.asset = asset || '';
    target.targetType = targetType || '';
    target.x = Number(x) || 0;
    target.y = 0;
    target.layer = layer || '';
    target.option = option || '';
    target.visible = false;
    target.alpha = 0;
  }

  showPrefab(tag, on, seconds, x, y, option) {
    const target = this.target('prefabs', tag || 'prefab');
    target.kind = 'prefab';
    target.visible = !!on;
    target.alpha = on ? 1 : 0;
    target.x = Number.isFinite(Number(x)) ? Number(x) : target.x || 0;
    target.y = Number.isFinite(Number(y)) ? Number(y) : target.y || 0;
    target.option = option || target.option || '';
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
  }

  showPrefabUi(tag, on, seconds, x, y) {
    const target = this.target('prefabs', tag || 'prefab');
    target.visible = !!on;
    target.alpha = on ? 1 : 0;
    target.x = Number.isFinite(Number(x)) ? Number(x) : target.x || 0;
    target.y = Number.isFinite(Number(y)) ? Number(y) : target.y || 0;
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
  }

  showPrefabAll(tag, asset, on, seconds, x, option) {
    const target = this.target('prefabs', tag || asset || 'prefaball');
    target.kind = 'prefaball';
    target.asset = asset || target.asset || '';
    target.visible = !!on;
    target.alpha = on ? 1 : 0;
    target.x = Number.isFinite(Number(x)) ? Number(x) : target.x || 0;
    target.option = option || target.option || '';
    target.transitionSeconds = Math.max(0, Number(seconds) || 0);
  }

  deletePrefabUi(tag) {
    const target = this.target('prefabs', tag);
    target.deleted = true;
    target.visible = false;
    target.alpha = 0;
  }

  deletePrefab(tag) {
    const target = this.target('prefabs', tag);
    target.deleted = true;
    target.visible = false;
    target.alpha = 0;
  }

  deletePrefabAll() {
    for (const target of Object.values(this.state.prefabs)) {
      target.deleted = true;
      target.visible = false;
      target.alpha = 0;
    }
  }

  setPriority(tag, targetType, priority, frontBack, group) {
    const type = normalizeTargetType(targetType);
    const item = this.sceneTargetForType(type, tag);
    item.priority = Number(priority) || 0;
    item.frontBack = frontBack || '';
    item.group = group || '';
  }

  showItem(on, itemId) {
    const target = this.target('objects', `item:${itemId || 'item'}`);
    target.kind = 'item';
    target.asset = String(itemId || '');
    target.visible = !!on;
    target.alpha = on ? 1 : 0;
  }

  shakeAll(x, y, z, count, seconds, random, value, loop) {
    this.applyShakeToElement(el.stage, 'shakeall', { x, y, z, count, seconds, random, value, loop });
  }

  stopShakeAll() {
    el.stage.getAnimations().forEach((animation) => {
      if (animation.effect?.target === el.stage) animation.cancel();
    });
  }

  shakeTarget(targetType, tag, x, y, seconds, count, random, loop, value) {
    const type = normalizeTargetType(targetType);
    if (type === 'back') {
      this.applyShakeToElement(el.bgLayer, `shake:${type}`, { x, y, count, seconds, random, loop, value });
      return;
    }
    const item = this.sceneTargetForType(type, tag);
    item.shake = { x, y, seconds, count, random, loop, value, nonce: (item.shake?.nonce || 0) + 1 };
  }

  jumpTarget(targetType, tag, power, seconds, count, loop) {
    const item = this.sceneTargetForType(normalizeTargetType(targetType), tag);
    item.jump = {
      power: Number(power) || 0,
      seconds: Math.max(0.001, Number(seconds) || 1),
      count: Math.max(1, Number(count) || 1),
      loop: Boolean(loop),
      nonce: (item.jump?.nonce || 0) + 1,
    };
  }

  stopJumpTarget(targetType, tag) {
    const item = this.sceneTargetForType(normalizeTargetType(targetType), tag);
    item.jump = { ...(item.jump || {}), stopNonce: (item.jump?.stopNonce || 0) + 1 };
    const key = item.loaded ? `character:${item.tag}` : `token:${item.tag}`;
    const node = el.sceneLayer.querySelector(`[data-scene-key="${cssEscape(key)}"]`);
    if (node) this.cancelAnimationById(node, `jump:${item.tag}`);
  }

  applyShakeToElement(node, id, options) {
    const duration = Math.max(0.001, Number(options.seconds) || 1) * 1000;
    const requestedIterations = Math.max(1, Number(options.count) || 1);
    const maxIterations = Math.max(1, Math.ceil(SCENE_SHAKE_MAX_MS / duration));
    const iterations = options.loop ? maxIterations : Math.min(requestedIterations, maxIterations);
    const x = Number(options.x) || 0;
    const y = Number(options.y) || 0;
    this.cancelAnimationById(node, id);
    const animation = node.animate([
      { transform: node.style.transform || 'translate(0, 0)' },
      { transform: `${node.style.transform || ''} translate(${x}px, ${-y}px)` },
      { transform: `${node.style.transform || ''} translate(${-x}px, ${y}px)` },
      { transform: node.style.transform || 'translate(0, 0)' },
    ], { duration, iterations, easing: 'linear' });
    animation.id = id;
    window.setTimeout(() => {
      try { animation.cancel(); } catch (_) {}
    }, Math.min(SCENE_SHAKE_MAX_MS, duration * iterations) + 80);
  }

  applyJumpToElement(node, item, unitScale) {
    if (item.jump?.stopNonce && node.dataset.jumpStopNonce !== String(item.jump.stopNonce)) {
      node.dataset.jumpStopNonce = String(item.jump.stopNonce);
      this.cancelAnimationById(node, `jump:${item.tag}`);
    }
    if (!item.jump?.nonce || node.dataset.jumpNonce === String(item.jump.nonce)) return;
    node.dataset.jumpNonce = String(item.jump.nonce);
    const id = `jump:${item.tag}`;
    this.cancelAnimationById(node, id);
    const baseTransform = node.style.transform || 'translate(-50%, -50%)';
    const power = Number(item.jump.power) || 0;
    const offset = -power * unitScale;
    const duration = Math.max(0.001, Number(item.jump.seconds) || 1) * 1000;
    const iterations = item.jump.loop ? Infinity : Math.max(1, Number(item.jump.count) || 1);
    const animation = node.animate([
      { transform: baseTransform },
      { transform: `${baseTransform} translateY(${offset}px)` },
      { transform: baseTransform },
    ], { duration, iterations, easing: 'ease-in-out' });
    animation.id = id;
  }

  cancelAnimationById(node, id) {
    node.getAnimations().forEach((animation) => {
      if (animation.id === id) animation.cancel();
    });
  }

  sceneTargetForType(type, tag) {
    if (type === 'subimage') return this.target('subimages', tag || 'subimage');
    if (type === 'prefab' || type === 'prefabui') return this.target('prefabs', tag || 'prefab');
    if (type === 'chara' || type === 'character') return this.target('characters', tag || 'chara');
    return this.target('objects', tag || type || 'object');
  }

  applyLayerTransforms() {
    const rect = el.stage.getBoundingClientRect();
    const unitScale = Math.max(0.01, (rect.height || 1) / 2048);
    const camera = this.state.camera || {};
    const bg = this.state.backgroundTransform || {};
    const cameraTransform = `translate(${-Number(camera.x || 0) * unitScale}px, ${Number(camera.y || 0) * unitScale}px) scale(${Number(camera.zoom) || 1})`;
    const cameraTransition = `transform ${Math.max(0, Number(camera.seconds) || 0) * 1000}ms ${camera.easing || 'linear'}`;
    for (const layer of [el.live2dCanvas, el.mosaicLayer, el.fallbackTexture, el.sceneLayer]) {
      layer.style.transition = mergeTransition(layer.style.transition, cameraTransition);
      layer.style.transformOrigin = '50% 50%';
      layer.style.transform = cameraTransform;
    }
    const blurScale = el.stage.classList.contains('background-blur-active') ? 1.035 : 1;
    const bgTransform = `${cameraTransform} translate(${Number(bg.x || 0) * unitScale}px, ${-Number(bg.y || 0) * unitScale}px) scale(${(Number(bg.scaleX) || 1) * blurScale}, ${(Number(bg.scaleY) || 1) * blurScale})`;
    const bgTransition = `transform ${Math.max(0, Number(bg.seconds || camera.seconds) || 0) * 1000}ms ${bg.easing || camera.easing || 'linear'}`;
    el.bgLayer.style.transition = mergeTransition(el.bgLayer.style.transition, bgTransition);
    el.bgLayer.style.transformOrigin = '50% 50%';
    el.bgLayer.style.transform = bgTransform;
  }

  verifyBackgroundImage(backgroundName) {
    const image = new Image();
    image.onerror = () => setStatus(`background asset missing: ${backgroundName}`, true);
    image.src = `${BG_DATA_ROOT}${backgroundName}.png`;
  }

  render() {
    const activeKeys = new Set();
    const stageRect = el.stage.getBoundingClientRect();
    const unitScale = Math.max(0.01, (stageRect.height || 1) / 2048);
    this.applyLayerTransforms();

    Object.values(this.state.characters).forEach((item, index) => {
      if (item.deleted || !item.loaded) return;
      this.renderCharacter(item, index, stageRect, unitScale, activeKeys);
    });

    [
      ...Object.values(this.state.objects),
      ...Object.values(this.state.stills),
      ...Object.values(this.state.subimages),
      ...Object.values(this.state.prefabs),
    ].filter((item) => item.visible !== false && !item.deleted).forEach((item) => {
      this.renderToken(item, activeKeys, stageRect, unitScale);
    });

    for (const child of Array.from(el.sceneLayer.children)) {
      if (!activeKeys.has(child.dataset.sceneKey)) child.remove();
    }
  }

  renderToken(item, activeKeys, stageRect, unitScale) {
    const key = `token:${item.kind || 'scene'}:${item.tag}`;
    if (!item.imageSrc) {
      el.sceneLayer.querySelector(`[data-scene-key="${cssEscape(key)}"]`)?.remove();
      return;
    }
    activeKeys.add(key);
    let node = el.sceneLayer.querySelector(`[data-scene-key="${cssEscape(key)}"]`);
    if (!node) {
      node = document.createElement('div');
      node.className = 'scene-token';
      node.dataset.sceneKey = key;
      el.sceneLayer.appendChild(node);
    }
    const x = (stageRect.width || 1) * 0.5 + (Number(item.x) || 0) * unitScale;
    const y = (stageRect.height || 1) * 0.5 - (Number(item.y) || 0) * unitScale;
    const scale = clamp(Number(item.scale) || 1, .2, 4);
    node.title = item.tag;
    node.classList.toggle('image-token', !!item.imageSrc);
    node.classList.toggle('full-frame-token', !!item.fullFrame);
    if (item.imageSrc && !item.fullFrame) {
      const baseWidth = Math.max(1, Number(item.assetWidth) || 320);
      const baseHeight = Math.max(1, Number(item.assetHeight) || 180);
      node.style.width = `${baseWidth * unitScale}px`;
      node.style.height = `${baseHeight * unitScale}px`;
    } else {
      node.style.width = '';
      node.style.height = '';
    }
    node.style.left = `${x}px`;
    node.style.top = `${y}px`;
    node.style.opacity = String(clamp(Number(item.alpha ?? 1), 0, 1));
    node.style.zIndex = String(80 + (Number(item.priority) || 0));
    node.style.transitionDuration = `${Math.max(0, Number(item.transitionSeconds) || 0) * 1000}ms`;
    node.style.transitionTimingFunction = item.easing || 'linear';
    node.style.backgroundImage = item.imageSrc ? `url("${item.imageSrc}")` : '';
    node.textContent = item.imageSrc ? '' : (item.stillIndex ? `${item.asset || item.tag || ''} #${item.stillIndex}` : (item.asset || item.tag || ''));
    node.style.transform = item.fullFrame
      ? `translate(-50%, -50%) rotate(${Number(item.rotation) || 0}deg)`
      : `translate(-50%, -50%) scale(${Number(item.scaleX) || scale}, ${Number(item.scaleY) || scale}) rotate(${Number(item.rotation) || 0}deg)`;
    if (item.shake?.nonce && node.dataset.shakeNonce !== String(item.shake.nonce)) {
      node.dataset.shakeNonce = String(item.shake.nonce);
      this.applyShakeToElement(node, `shake:${item.tag}`, item.shake);
    }
    this.applyJumpToElement(node, item, unitScale);
  }

  renderCharacter(item, index, stageRect, unitScale, activeKeys) {
    const key = `character:${item.tag}`;
    activeKeys.add(key);
    let node = el.sceneLayer.querySelector(`[data-scene-key="${cssEscape(key)}"]`);
    if (!node) {
      node = document.createElement('div');
      node.className = 'scene-character';
      node.dataset.sceneKey = key;
      node.innerHTML = `
        <div class="scene-character-body">
          <img class="scene-character-body-image" alt="">
          <img class="scene-character-face-image" alt="">
        </div>
        <div class="scene-character-emotion"></div>
      `;
      el.sceneLayer.appendChild(node);
    }

    const rootRect = item.asset.rootRect || {};
    const rootSize = rectSize(rootRect, 2048, 2048);
    const rootWidth = rootSize.x * unitScale;
    const rootHeight = rootSize.y * unitScale;
    const stageCenterX = (stageRect.width || 1) * 0.5;
    const stageCenterY = (stageRect.height || 1) * 0.5;
    const finalX = stageCenterX + (Number(item.x) || 0) * unitScale;
    const finalY = stageCenterY - (Number(item.y) || 0) * unitScale;
    const seconds = Math.max(0, Number(item.transitionSeconds) || 0);
    const timing = item.easing || 'linear';
    const alpha = item.visible === false ? 0 : clamp(Number(item.alpha) || 0, 0, 1);

    node.dataset.characterId = item.characterId || '';
    node.dataset.face = currentCharaFaceKey(item);
    node.dataset.emotion = item.emotion || '';
    node.style.width = `${rootWidth}px`;
    node.style.height = `${rootHeight}px`;
    node.style.left = `${finalX}px`;
    node.style.top = `${finalY}px`;
    node.style.opacity = String(alpha);
    node.style.zIndex = String(40 + index);
    node.style.filter = characterFilter(item);
    node.style.transitionDuration = `${seconds * 1000}ms`;
    node.style.transitionTimingFunction = timing;
    node.style.transform = `translate(-50%, -50%) scale(${clamp(Number(item.scale) || 1, 0.05, 5)})`;

    this.renderCharacterBody(node, item, unitScale);
    this.renderCharacterEmotion(node, item, unitScale);
    this.applyCharacterReaction(node, item);
    this.applyJumpToElement(node, item, unitScale);
  }

  renderCharacterBody(node, item, unitScale) {
    const body = node.querySelector('.scene-character-body');
    const bodyImage = node.querySelector('.scene-character-body-image');
    const faceImage = node.querySelector('.scene-character-face-image');
    const bodyRect = item.asset.bodyRect || {};
    const bodySize = rectSize(bodyRect, 1024, 1600);
    const bodyPosition = rectPosition(bodyRect);
    const bodyScale = rectScale(bodyRect, 1);
    const bodyPivot = rectPivot(bodyRect);
    const bodyWidth = bodySize.x * unitScale;
    const bodyHeight = bodySize.y * unitScale;

    body.style.width = `${bodyWidth}px`;
    body.style.height = `${bodyHeight}px`;
    body.style.left = `calc(50% + ${bodyPosition.x * unitScale}px)`;
    body.style.top = `calc(50% + ${-bodyPosition.y * unitScale}px)`;
    body.style.transform = `translate(${-bodyPivot.x * 100}%, ${-(1 - bodyPivot.y) * 100}%) scale(${bodyScale.x}, ${bodyScale.y})`;

    const bodySrc = `${item.assetBase}${item.asset.files.body}`;
    if (bodyImage.dataset.src !== bodySrc) {
      bodyImage.src = bodySrc;
      bodyImage.dataset.src = bodySrc;
    }

    const normal = item.asset.faces?.normal;
    showPortraitFace(faceImage, item.asset, this.characterFaceUrl(item),
                     normal ? item.assetBase + normal : '');
  }

  renderCharacterEmotion(node, item, unitScale) {
    const emotionNode = node.querySelector('.scene-character-emotion');
    const emotion = normalizeAssetKey(item.emotion);
    if (!emotion) {
      emotionNode.hidden = true;
      emotionNode.replaceChildren();
      emotionNode.dataset.emotion = '';
      return;
    }

    const asset = app.emotionAssets.get(emotion);
    const emotionRect = item.asset.emotionRect || {};
    const attachment = emotionAttachmentTransform(item.asset);
    const prefabRootRect = asset?.rootRect || {};
    const prefabRootPosition = rectPosition(prefabRootRect);
    const prefabRootScale = rectScale(prefabRootRect, 1);
    const position = {
      x: attachment.position.x + prefabRootPosition.x,
      y: attachment.position.y + prefabRootPosition.y,
    };
    const scale = {
      x: attachment.scale.x * prefabRootScale.x,
      y: attachment.scale.y * prefabRootScale.y,
    };
    const pivot = rectPivot(prefabRootRect);
    const rootSize = rectSize(asset?.rootRect || emotionRect, 150, 150);
    emotionNode.hidden = false;
    emotionNode.dataset.emotion = emotion;
    emotionNode.dataset.nonce = String(item.emotionNonce || 0);
    emotionNode.style.width = `${rootSize.x * unitScale}px`;
    emotionNode.style.height = `${rootSize.y * unitScale}px`;
    emotionNode.style.left = `calc(50% + ${position.x * unitScale}px)`;
    emotionNode.style.top = `calc(50% + ${-position.y * unitScale}px)`;
    emotionNode.style.transform = `translate(${-pivot.x * 100}%, ${-(1 - pivot.y) * 100}%) scale(${scale.x}, ${scale.y})`;

    if (asset?.parts?.length) {
      if (emotionNode.dataset.renderKey !== `${emotion}:${asset.parts.length}`) {
        emotionNode.replaceChildren(...asset.parts.map((part, index) => createEmotionPart(part, index)));
        emotionNode.dataset.renderKey = `${emotion}:${asset.parts.length}`;
      }
      for (const child of Array.from(emotionNode.children)) {
        const part = asset.parts[Number(child.dataset.partIndex) || 0];
        applyEmotionPartLayout(child, part, unitScale);
      }
    } else {
      const fallbackSrc = `${CHARA_EMOTION_ROOT}${emotion}.png`;
      if (emotionNode.dataset.renderKey !== `${emotion}:fallback`) {
        const image = document.createElement('img');
        image.className = 'scene-character-emotion-part';
        image.alt = '';
        image.dataset.partIndex = '0';
        emotionNode.replaceChildren(image);
        emotionNode.dataset.renderKey = `${emotion}:fallback`;
      }
      const image = emotionNode.firstElementChild;
      const fallbackPart = {
        file: `${emotion}.png`,
        position: { x: 0, y: 0 },
        size: rootSize,
        pivot: { x: 0.5, y: 0.5 },
        localScale: { x: 1, y: 1 },
      };
      if (image.dataset.src !== fallbackSrc) {
        image.src = fallbackSrc;
        image.dataset.src = fallbackSrc;
      }
      applyEmotionPartLayout(image, fallbackPart, unitScale);
    }
  }

  applyCharacterReaction(node, item) {
    const nonce = String(item.reactionNonce || 0);
    if (!item.reaction || node.dataset.reactionNonce === nonce) return;
    node.dataset.reactionNonce = nonce;
    const seconds = Math.max(0.1, Number(item.reactionSeconds) || 1);
    const duration = seconds * 1000;
    if (item.reaction === 'jump') {
      node.animate([
        { transform: node.style.transform },
        { transform: `${node.style.transform} translateY(-34px)` },
        { transform: node.style.transform },
      ], { duration, easing: 'ease-out' });
    } else if (item.reaction === 'nod') {
      node.animate([
        { transform: node.style.transform },
        { transform: `${node.style.transform} translateY(18px)` },
        { transform: node.style.transform },
      ], { duration, easing: 'ease-in-out' });
    } else if (item.reaction === 'shake') {
      node.animate([
        { transform: `${node.style.transform} translateX(0)` },
        { transform: `${node.style.transform} translateX(-24px)` },
        { transform: `${node.style.transform} translateX(24px)` },
        { transform: `${node.style.transform} translateX(0)` },
      ], { duration, easing: 'ease-in-out' });
    }
  }

  characterFaceUrl(item) {
    const faces = item.asset?.faces || {};
    const faceKey = currentCharaFaceKey(item);
    const path = faces[faceKey] || faces[item.baseFace] || faces.normal || Object.values(faces)[0];
    return path ? `${item.assetBase}${path}` : '';
  }
}

class NovelModelSound {
  constructor() {
    this.elements = new Map();
    this.mediaSources = new WeakMap();
    this.voiceAnalysers = new Map();
    this.storyCues = {};
    this.globalCueSources = [];
    this.basePath = '';
    this.unlocked = false;
    this.blocked = false;
    this.audioContext = null;
    this.pendingVoices = new Map();
  }

  loadStory(story, basePath) {
    this.stopAll();
    this.storyCues = story.audio?.cues || {};
    this.globalCueSources = app.globalAudio?.sources || [];
    this.basePath = basePath;
    this.pendingVoices.clear();
  }

  unlock() {
    this.unlocked = true;
    this.blocked = false;
    try { this.ensureAudioContext()?.resume?.(); } catch (_) {}
    const currentVoice = app.controller?.message?.state?.voiceCue || '';
    for (const [key, audio] of this.elements.entries()) {
      if (!audio.src || !audio.paused) continue;
      if (audio.ended || audio.dataset.status === 'playend' || audio.dataset.status === 'stop' || audio.dataset.status === 'error') continue;
      const isLoop = audio.dataset.loop === 'true';
      const isCurrentVoice = key.startsWith('voice:') && audio.dataset.cue === currentVoice;
      if (isLoop || isCurrentVoice) {
        audio.dataset.status = 'prep';
        audio.play()
          .then(() => {
            if (!audio.paused && !audio.ended) audio.dataset.status = 'playing';
          })
          .catch((error) => {
            const blocked = error?.name === 'NotAllowedError';
            if (blocked) this.blocked = true;
            audio.dataset.status = blocked ? 'blocked' : (audio.error ? 'error' : 'prep');
          });
      }
    }
  }

  play(cueName, channel, tag, options = {}) {
    const resolved = this.resolveCue(cueName);
    if (!resolved) {
      if (cueName) setStatus(`missing cue: ${cueName}`, true);
      return;
    }
    const { cue, basePath } = resolved;
    const key = `${channel}:${tag || channel}`;
    let audio = this.elements.get(key);
    if (!audio) {
      audio = new Audio();
      audio.preload = 'auto';
      this.installAudioStateHandlers(audio);
      this.elements.set(key, audio);
    }
    audio.pause();
    audio.fadeId=(audio.fadeId||0)+1;
    audio.src = `${basePath}${cue.path}`;
    audio.dataset.fallbackSrc = cue.fallbackPath ? `${basePath}${cue.fallbackPath}` : '';
    audio.dataset.directSe = cue.directSe ? 'true' : 'false';
    const targetVolume = clamp(options.volume ?? 1, 0, 1);
    const fadeInSeconds = Math.max(0, Number(options.fadeInSeconds) || 0);
    audio.volume = fadeInSeconds > 0 ? 0 : targetVolume;
    audio.loop = Boolean(options.loop);
    audio.dataset.loop = String(audio.loop);
    audio.dataset.channel = channel;
    audio.dataset.tag = tag || channel;
    audio.dataset.key = key;
    audio.dataset.baseVolume = String(targetVolume);
    audio.dataset.cue = cueName;
    audio.dataset.status = 'prep';
    audio.dataset.endedAt = '';
    audio.dataset.startedAt = String(performance.now());
    audio.dataset.triedFallback = 'false';
    audio.currentTime = 0;
    if (channel === 'voice') this.attachVoiceAnalyser(key, audio);
    try { this.audioContext?.resume?.(); } catch (_) {}
    audio.play().catch((error) => {
      const blocked = error?.name === 'NotAllowedError';
      if (blocked) this.blocked = true;
      audio.dataset.status = blocked ? 'blocked' : (audio.error ? 'error' : 'prep');
      if (blocked) setStatus('click to enable audio');
      else if (audio.error) setStatus(`${cueName}: ${error?.message || error}`, true);
    });
    if (fadeInSeconds > 0) fadeAudio(audio, targetVolume, fadeInSeconds);
    return audio;
  }

  queueVoice(cueName, enabled = true) {
    const cue = String(cueName || '');
    if (!cue) return;
    this.pendingVoices.set(cue, Boolean(enabled));
  }

  consumeMessageVoice(preferredCue = '') {
    const cue = String(preferredCue || '');
    if (cue) {
      if (this.pendingVoices.has(cue) && !this.pendingVoices.get(cue)) {
        this.pendingVoices.delete(cue);
        return '';
      }
      this.pendingVoices.delete(cue);
      return cue;
    }
    for (const [pendingCue, enabled] of this.pendingVoices.entries()) {
      this.pendingVoices.delete(pendingCue);
      if (enabled) return pendingCue;
    }
    return '';
  }

  preloadCue(cueName) {
    const resolved = this.resolveCue(cueName);
    if (!resolved) return false;
    const audio = new Audio();
    audio.preload = 'auto';
    audio.src = `${resolved.basePath}${resolved.cue.path}`;
    audio.load();
    return true;
  }

  resolveCue(cueName) {
    const exactName = String(cueName || '');
    const safeName = normalizeAudioCueKey(exactName);
    const storyCue = this.storyCues[exactName] || this.storyCues[safeName];
    if (storyCue) return { cue: storyCue, basePath: this.basePath };
    const sources = [...this.globalCueSources].sort((left, right) => {
      const leftCurrent = this.basePath.startsWith(left.basePath) ? 0 : 1;
      const rightCurrent = this.basePath.startsWith(right.basePath) ? 0 : 1;
      return leftCurrent - rightCurrent;
    });
    for (const source of sources) {
      const globalCue = source.cues?.[exactName] || source.cues?.[safeName];
      if (globalCue) return { cue: globalCue, basePath: source.basePath };
    }
    return null;
  }

  cueDuration(cueName) {
    const resolved = this.resolveCue(cueName);
    return Number(resolved?.cue?.duration) || 0;
  }

  installAudioStateHandlers(audio) {
    audio.addEventListener('playing', () => {
      audio.dataset.status = 'playing';
    });
    audio.addEventListener('waiting', () => {
      if (!audio.ended) audio.dataset.status = 'prep';
    });
    audio.addEventListener('stalled', () => {
      if (!audio.ended) audio.dataset.status = 'prep';
    });
    audio.addEventListener('ended', () => {
      audio.dataset.status = 'playend';
      audio.dataset.endedAt = String(performance.now());
      this.cleanupLiveChannelForAudio(audio);
    });
    audio.addEventListener('pause', () => {
      if (!audio.ended && audio.dataset.status !== 'prep' && audio.dataset.status !== 'blocked') {
        audio.dataset.status = 'stop';
      }
    });
    audio.addEventListener('error', () => {
      if (audio.dataset.fallbackSrc && audio.src !== audio.dataset.fallbackSrc && audio.dataset.triedFallback !== 'true') {
        audio.dataset.triedFallback = 'true';
        audio.src = audio.dataset.fallbackSrc;
        audio.load();
        audio.play().catch(() => {
          audio.dataset.status = 'error';
        });
        return;
      }
      if (audio.dataset.directSe === 'true') setStatus(`missing cue: ${audio.dataset.cue}`, true);
      audio.dataset.status = 'error';
      this.cleanupLiveChannelForAudio(audio);
    });
  }

  cleanupLiveChannelForAudio(audio) {
    const tag = audio.dataset.tag || '';
    if (!tag || !window._liveChannels?.[tag]) return;
    const info = window._liveChannels[tag];
    if (info.audio && info.audio !== audio) return;
    if (audio.loop || info.type === 'bgm') return;
    delete window._liveChannels[tag];
  }

  setLiveVolume(type, factor) {
    const targetType = String(type || '');
    const multiplier = clamp(Number(factor) || 0, 0, 1);
    const handled = new Set();
    if (window._liveChannels) {
      for (const [tag, info] of Object.entries(window._liveChannels)) {
        if (!info || info.type !== targetType) continue;
        const audio = info.audio
          || this.elements.get(info.key || `${info.channel || targetType}:${tag}`)
          || this.findLiveAudio(tag, targetType);
        if (!this.isLiveAudioActive(audio)) {
          delete window._liveChannels[tag];
          continue;
        }
        audio.volume = clamp((Number(info.origVolume) || 0) * multiplier, 0, 1);
        handled.add(audio);
      }
    }
    for (const audio of this.elements.values()) {
      if (handled.has(audio)) continue;
      if (!this.isLiveAudioActive(audio)) continue;
      if (this.volumeTypeForAudio(audio) !== targetType) continue;
      const base = Number(audio.dataset.baseVolume);
      audio.volume = clamp((Number.isFinite(base) ? base : audio.volume) * multiplier, 0, 1);
    }
  }

  isLiveAudioActive(audio) {
    return !!(audio?.src && !audio.ended && audio.dataset.status !== 'playend' && audio.dataset.status !== 'stop' && audio.dataset.status !== 'error');
  }

  findLiveAudio(tag, type) {
    for (const audio of this.elements.values()) {
      if (audio.dataset.tag !== tag) continue;
      if (this.volumeTypeForAudio(audio) !== type) continue;
      return audio;
    }
    return null;
  }

  volumeTypeForAudio(audio) {
    const channel = audio?.dataset?.channel || '';
    return channel === 'bgv' ? 'bgm' : channel;
  }

  ensureAudioContext() {
    if (this.audioContext) return this.audioContext;
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextClass) return null;
    this.audioContext = new AudioContextClass();
    return this.audioContext;
  }

  attachVoiceAnalyser(key, audio) {
    const context = this.ensureAudioContext();
    if (!context) return;
    let item = this.mediaSources.get(audio);
    if (!item) {
      const source = context.createMediaElementSource(audio);
      const analyser = context.createAnalyser();
      analyser.fftSize = 1024;
      analyser.smoothingTimeConstant = 0.15;
      source.connect(analyser);
      analyser.connect(context.destination);
      item = {
        source,
        analyser,
        data: new Float32Array(analyser.frequencyBinCount),
        timeData: new Uint8Array(analyser.fftSize),
        audio,
      };
      this.mediaSources.set(audio, item);
    }
    this.voiceAnalysers.set(key, item);
  }

  currentVoiceAnalyser() {
    for (const [key, item] of this.voiceAnalysers.entries()) {
      if (!key.startsWith('voice:')) continue;
      if (item.audio?.src && !item.audio.paused && !item.audio.ended) return item;
    }
    return null;
  }

  currentVoiceTimeSeconds() {
    const item = this.currentVoiceAnalyser();
    return item?.audio ? item.audio.currentTime : 0;
  }

  currentVoiceLengthSeconds() {
    const item = this.currentVoiceAnalyser();
    if (!item?.audio) return 0;
    if (Number.isFinite(item.audio.duration)) return item.audio.duration;
    const cueName = item.audio.dataset.cue;
    return this.cueDuration(cueName);
  }

  currentVoiceMouthOpening() {
    const item = this.currentVoiceAnalyser();
    if (!item) return 0;
    item.analyser.getByteTimeDomainData(item.timeData);
    let sumSquares = 0;
    for (let i = 0; i < item.timeData.length; i += 1) {
      const normalized = (item.timeData[i] - 128) / 128;
      sumSquares += normalized * normalized;
    }
    const rms = Math.sqrt(sumSquares / item.timeData.length);
    return clamp(rms * 5.5, 0, 1);
  }

  syntheticVoiceMouthOpening(audio) {
    if (!audio || audio.paused || audio.ended) return 0;
    const time = Math.max(0, Number(audio.currentTime) || 0);
    const duration = Number.isFinite(audio.duration) ? audio.duration : this.cueDuration(audio.dataset.cue);
    const fadeIn = clamp(time / 0.12, 0, 1);
    const fadeOut = duration > 0 ? clamp((duration - time) / 0.18, 0, 1) : 1;
    const envelope = Math.min(fadeIn, fadeOut);
    const syllable = 0.5 + 0.5 * Math.sin(time * 32);
    const phrase = 0.5 + 0.5 * Math.sin(time * 11 + 0.8);
    return envelope * L2D_LIP_SYNC.maxOpening * (0.18 + 0.42 * syllable * phrase);
  }

  fadeChannel(channel, tag, volume, seconds) {
    const targetVolume = clamp(volume, 0, 1);
    const duration = Math.max(0, Number(seconds) || 0);
    const tagText = String(tag || '');
    const keyPrefix = `${channel}:${tagText}`;
    const allTags = !tagText || tagText.toUpperCase() === 'ALL';
    for (const [key, audio] of this.elements.entries()) {
      if (allTags) {
        if (!key.startsWith(`${channel}:`)) continue;
      } else if (key !== keyPrefix) {
        continue;
      }
      if (!audio.src || audio.ended || audio.dataset.status === 'playend') continue;
      fadeAudio(audio, targetVolume, duration, () => {
        if (targetVolume <= 0) {
          audio.pause();
          audio.currentTime = 0;
        }
      });
    }
  }

  fadeStop(channel, tag, seconds) {
    const keyPrefix = `${channel}:${tag || ''}`;
    for (const [key, audio] of this.elements.entries()) {
      if (tag && key !== keyPrefix) continue;
      if (!tag && !key.startsWith(`${channel}:`)) continue;
      fadeAudio(audio, 0, seconds, () => {
        audio.pause();
        audio.currentTime = 0;
      });
    }
  }

  stopVoiceAll() {
    this.fadeStop('voice', '', 0);
    this.voiceAnalysers.clear();
    this.pendingVoices.clear();
    if (window._liveChannels) delete window._liveChannels.voice;
  }

  stopAll() {
    for (const audio of this.elements.values()) {
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
    }
    this.elements.clear();
    this.voiceAnalysers.clear();
    this.pendingVoices.clear();
    if (window._liveChannels) window._liveChannels = {};
  }

  currentLabels() {
    return Array.from(this.elements.entries())
      .filter(([, audio]) => audio.src && !audio.paused)
      .map(([key, audio]) => `${key}:${audio.dataset.cue || '?'}`);
  }

  isVoicePendingOrPlaying(cueName = '') {
    for (const [key, audio] of this.elements.entries()) {
      if (!key.startsWith('voice:')) continue;
      if (cueName && audio.dataset.cue !== cueName) continue;
      const status = audio.dataset.status || '';
      if (status === 'blocked' || status === 'error' || status === 'playend' || status === 'stop') continue;
      if (status === 'prep' || status === 'playing') return true;
      if (audio.src && !audio.ended && audio.readyState < HTMLMediaElement.HAVE_ENOUGH_DATA) return true;
      if (audio.src && !audio.ended && !audio.paused) return true;
    }
    return false;
  }

  voiceEndedAt(cueName = '') {
    let endedAt = 0;
    for (const [key, audio] of this.elements.entries()) {
      if (!key.startsWith('voice:')) continue;
      if (cueName && audio.dataset.cue !== cueName) continue;
      if (audio.dataset.status !== 'playend') continue;
      endedAt = Math.max(endedAt, Number(audio.dataset.endedAt) || 0);
    }
    return endedAt;
  }

  remainingVoiceMs(cueName = '') {
    let remaining = 0;
    for (const [key, audio] of this.elements.entries()) {
      if (!key.startsWith('voice:')) continue;
      if (cueName && audio.dataset.cue !== cueName) continue;
      if (!this.isVoicePendingOrPlaying(audio.dataset.cue || '')) continue;
      const cueDuration = this.cueDuration(audio.dataset.cue);
      const duration = Number.isFinite(audio.duration) ? audio.duration : cueDuration;
      if (duration > 0) remaining = Math.max(remaining, Math.max(0, duration - audio.currentTime) * 1000);
      else remaining = Math.max(remaining, AUTO_CHECK_MS);
    }
    return remaining;
  }
}

class NovelModelLive2D {
  constructor() {
    this.app = null;
    this.model = null;
    this.canvasClip = null;
    this.ready = false;
    this.visible = false;
    this.hasFallbackTexture = false;
    this.basePath = '';
    this.motionMap = new Map();
    this.groupParameterIds = new Map();
    this.mouthParameterIds = new Set();
    this.motionGeneration = new Map();
    this.motionQueues = new Map();
    this.parameterLayers = new Map();
    this.lastMotionByGroup = new Map();
    this.heldParameters = new Map();
    this.appliedParameterIds = new Set();
    this.holdFrame = 0;
    this.live2dMotionUpdateHandler = null;
    this.live2dUpdateHandler = null;
    this.live2dUpdateHookInstalled = false;
    this.currentMotion = '';
    this.lipSync = null;
    this.lipSyncModeMulti = true;
    this.mosaicMode = 'off';
    this.mosaicDrawables = [];
    this.backgroundDrawables = [];
    this.backgroundIndexSet = new Set();
    this.mosaicScratch = document.createElement('canvas');
    this.mosaicStatus = 'uninitialized';
    this.mosaicDrawPatchInstalled = false;
  }

  reset() {
    this.ready = false;
    this.visible = false;
    this.hasFallbackTexture = false;
    this.currentMotion = '';
    this.motionMap.clear();
    this.groupParameterIds.clear();
    this.mouthParameterIds.clear();
    this.motionGeneration.clear();
    this.motionQueues.clear();
    this.parameterLayers.clear();
    this.lastMotionByGroup.clear();
    this.heldParameters.clear();
    this.appliedParameterIds.clear();
    this.lipSync = null;
    this.lipSyncModeMulti = true;
    this.mosaicDrawables = [];
    this.backgroundDrawables = [];
    this.backgroundIndexSet.clear();
    this.mosaicStatus = 'uninitialized';
    this.mosaicDrawPatchInstalled = false;
    this.clearMosaicOverlay();
    if (this.holdFrame) cancelAnimationFrame(this.holdFrame);
    this.holdFrame = 0;
    this.uninstallLive2DUpdateHook();
    this.clearCanvasClip();
    if (this.model) {
      try { this.app?.stage?.removeChild(this.model); } catch (_) {}
      try { this.model.destroy(); } catch (_) {}
    }
    this.model = null;
    el.motionBadge.textContent = '';
    el.live2dCanvas.classList.remove('live2d-layer-visible');
    el.mosaicLayer.classList.remove('live2d-layer-visible');
    el.fallbackTexture.classList.remove('visible');
    el.fallbackTexture.removeAttribute('src');
    el.fallbackTexture.dataset.src = '';
  }

  async loadStory(story, basePath) {
    this.basePath = basePath;
    this.storyId = String(story?.id || story?.sourceId || '');
    this.buildMotionMap(story.live2d);
    const curvesReady = this.preloadMotionCurves();
    const fallback = story.live2d?.textures?.find((texture) => texture.name === 'texture_00') || story.live2d?.textures?.[0];
    if (fallback) {
      el.fallbackTexture.src = `${basePath}${fallback.path}`;
      el.fallbackTexture.dataset.src = el.fallbackTexture.src;
      this.hasFallbackTexture = true;
    }
    if (!story.live2d?.model3 || !window.PIXI?.live2d?.Live2DModel) {
      await curvesReady;
      setStatus(this.hasFallbackTexture ? 'Live2D fallback texture' : '');
      return;
    }
    try {
      this.ensurePixi();
      this.model = await window.PIXI.live2d.Live2DModel.from(`${basePath}${story.live2d.model3}`);
      await curvesReady;
      this.model.visible = false;
      this.model.autoInteract = false;
      this.disableSdkIdleMotion();
      this.disableSdkNaturalMotion();
      this.app.stage.addChild(this.model);
      this.disableTextureMipmaps();
      this.ready = true;
      this.cacheMosaicDrawables();
      this.cacheBackgroundDrawables();
      this.installMosaicDrawableSuppression();
      this.ensureParameterHoldLoop();
      this.fit();
      setStatus('Live2D ready');
    } catch (error) {
      setStatus(`Live2D fallback: ${error?.message || error}`, true);
    }
  }

  fullscreenFrame() {
    const width = el.stage.clientWidth || 1;
    const height = el.stage.clientHeight || 1;
    return { left: 0, top: 0, width, height, right: width, bottom: height };
  }

  cacheBackgroundDrawables() {
    const internal = this.model?.internalModel;
    const coreDrawables = internal?.coreModel?._model?.drawables;
    const ids = coreDrawables?.ids || [];
    const orders = coreDrawables?.renderOrders || [];
    const canvasWidth = Number(internal?.originalWidth) || 0;
    const canvasHeight = Number(internal?.originalHeight) || 0;
    const canvasArea = canvasWidth * canvasHeight;
    if (!ids.length || canvasArea <= 0) {
      this.backgroundDrawables = [];
      this.backgroundIndexSet.clear();
      return;
    }
    const minimumOrder = Math.min(...Array.from(orders, (value) => Number(value) || 0));
    const keywordPattern = /(?:^|_)(?:bg|background)|bed|futon|mattress|pillow|room|floor|wall|sky|window|curtain/i;
    const candidates = [];
    for (let index = 0; index < ids.length; index += 1) {
      const order = Number(orders[index]) || 0;
      if (order > minimumOrder + 6) continue;
      const bounds = this.drawableBounds(index);
      if (!bounds) continue;
      const area = Math.max(0, bounds.width) * Math.max(0, bounds.height);
      const id = String(ids[index]);
      const keyword = keywordPattern.test(id);
      if (!keyword && area < canvasArea * 0.06) continue;
      candidates.push({ index, id, order, area, keyword });
    }
    const hasNamedBackground = candidates.some((item) => item.keyword);
    this.backgroundDrawables = hasNamedBackground || candidates.length >= 3 ? candidates : [];
    this.backgroundIndexSet = new Set(this.backgroundDrawables.map((item) => item.index));
  }

  updateCanvasClip() {
    const internal = this.model?.internalModel;
    const canvasWidth = Number(internal?.originalWidth);
    const canvasHeight = Number(internal?.originalHeight);
    const stageWidth = el.stage.clientWidth || 1;
    const stageHeight = el.stage.clientHeight || 1;
    if (!this.model || !window.PIXI?.Point ||
        !Number.isFinite(canvasWidth) || canvasWidth <= 0 ||
        !Number.isFinite(canvasHeight) || canvasHeight <= 0) {
      this.clearCanvasClip();
      return;
    }

    const corners = [
      this.model.toGlobal(new PIXI.Point(0, 0)),
      this.model.toGlobal(new PIXI.Point(canvasWidth, 0)),
      this.model.toGlobal(new PIXI.Point(0, canvasHeight)),
      this.model.toGlobal(new PIXI.Point(canvasWidth, canvasHeight)),
    ];
    const frame = app.aspect169 ? this.fullscreenFrame() : null;
    const rawLeft = frame?.left ?? Math.min(...corners.map((point) => point.x));
    const rawRight = frame?.right ?? Math.max(...corners.map((point) => point.x));
    const rawTop = frame?.top ?? Math.min(...corners.map((point) => point.y));
    const rawBottom = frame?.bottom ?? Math.max(...corners.map((point) => point.y));
    if (![rawLeft, rawRight, rawTop, rawBottom].every(Number.isFinite) ||
        rawRight <= rawLeft || rawBottom <= rawTop) {
      this.clearCanvasClip();
      return;
    }

    const left = clamp(rawLeft, 0, stageWidth);
    const right = clamp(rawRight, 0, stageWidth);
    const top = clamp(rawTop, 0, stageHeight);
    const bottom = clamp(rawBottom, 0, stageHeight);
    const clip = `inset(${top}px ${Math.max(0, stageWidth - right)}px ${Math.max(0, stageHeight - bottom)}px ${left}px)`;
    this.canvasClip = { left, right, top, bottom, css: clip };
    for (const canvas of [el.live2dCanvas, el.mosaicLayer]) {
      canvas.style.clipPath = clip;
      canvas.style.webkitClipPath = clip;
    }
  }

  clearCanvasClip() {
    this.canvasClip = null;
    for (const canvas of [el.live2dCanvas, el.mosaicLayer]) {
      canvas.style.clipPath = '';
      canvas.style.webkitClipPath = '';
    }
  }
  ensurePixi() {
    this.configurePixiLive2DTextureSampling();
    if (this.app) {
      this.app.renderer.resize(el.stage.clientWidth || 1, el.stage.clientHeight || 1);
      return;
    }
    this.app = new PIXI.Application({
      view: el.live2dCanvas,
      resizeTo: el.stage,
      backgroundAlpha: 0,
      antialias: true,
      autoDensity: true,
      resolution: Math.min(window.devicePixelRatio || 1, 2),
      preserveDrawingBuffer: true,
    });
  }

  configurePixiLive2DTextureSampling() {
    if (!window.PIXI) return;
    try {
      if (PIXI.settings && PIXI.MIPMAP_MODES) PIXI.settings.MIPMAP_TEXTURES = PIXI.MIPMAP_MODES.OFF;
    } catch (_) {}
  }

  disableTextureMipmaps() {
    for (const texture of this.model?.textures || []) {
      const baseTexture = texture?.baseTexture;
      if (!baseTexture) continue;
      try {
        if (window.PIXI?.MIPMAP_MODES) baseTexture.mipmap = PIXI.MIPMAP_MODES.OFF;
      } catch (_) {}
      try { baseTexture.update?.(); } catch (_) {}
    }
  }

  buildMotionMap(live2d) {
    this.motionMap.clear();
    this.groupParameterIds.clear();
    this.mouthParameterIds.clear();
    for (const motion of live2d?.motions || []) {
      const entry = { ...motion, data: null };
      this.motionMap.set(normalizeKey(motion.name), entry);
      this.motionMap.set(normalizeKey(fileBase(motion.path)), entry);
    }
  }

  async preloadMotionCurves() {
    const basePath = this.basePath;
    const pending = [...new Set(this.motionMap.values())];
    const load = async (motion) => {
      if (!motion.path) return;
      try {
        motion.data = await fetchJson(`${basePath}${motion.path}`);
        if (this.storyId === '10310100012' && Array.isArray(motion.data?.Curves)) {
          let foundParam4 = false;
          motion.data.Curves = motion.data.Curves.filter((curve) => {
            if (curve?.Target !== 'Parameter' || curve.Id !== 'Param4') return true;
            if (foundParam4) return false;
            foundParam4 = true;
            return true;
          });
        }
        // 10510100012 uses Param2 for the white-overlay effect. Its exported
        // motions may contain an extra constant Param2=1 curve. Remove only
        // that resident curve and preserve any animated Param2 curve (notably
        // scene07), because those time-varying changes are part of the motion.
        if (this.storyId === '10510100012' && Array.isArray(motion.data?.Curves)) {
          const param2Curves = motion.data.Curves.filter((curve) =>
            curve?.Target === 'Parameter' && curve.Id === 'Param2'
          );
          if (param2Curves.length > 1) {
            motion.data.Curves = motion.data.Curves.filter((curve) => {
              if (curve?.Target !== 'Parameter' || curve.Id !== 'Param2') return true;
              const segments = Array.isArray(curve.Segments) ? curve.Segments : [];
              const values = segments.filter((_, index) => index % 3 === 1);
              const isConstantOne = values.length > 0 && values.every((value) => Math.abs(Number(value) - 1) < 1e-6);
              return !isConstantOne;
            });
          }
        }
        this.registerMotionParameters(motion);
      } catch (error) {
        motion.data = null;
      }
    };
    await Promise.all(Array.from({length: 4}, async () => {
      while (pending.length) await load(pending.shift());
    }));
  }

  registerMotionParameters(motion) {
    const group = motion.group || motion.name || 'default';
    if (!this.groupParameterIds.has(group)) this.groupParameterIds.set(group, new Set());
    const ids = this.groupParameterIds.get(group);
    for (const curve of motion.data?.Curves || []) {
      if (curve.Target === 'Parameter' && curve.Id) {
        ids.add(curve.Id);
        if (this.isMouthParameterId(curve.Id) || this.isMouthEmotionGroup(group)) {
          this.mouthParameterIds.add(curve.Id);
        }
      }
    }
  }

  show(asset) {
    this.visible = true;
    if (this.model) {
      this.model.visible = true;
      el.live2dCanvas.classList.add('live2d-layer-visible');
      el.mosaicLayer.classList.add('live2d-layer-visible');
      el.fallbackTexture.classList.remove('visible');
      this.fit();
      this.renderMosaicOverlay();
      if (!this.parameterLayers.has('Scene')) this.startDefaultIdleMotion();
    } else {
      el.fallbackTexture.classList.toggle('visible', this.hasFallbackTexture);
    }
    el.motionBadge.textContent = asset || LIVE2D_TAG;
  }

  async waitLoadComplete(token) {
    const started = performance.now();
    while (token === app.runToken && this.visible && !this.ready && !this.hasFallbackTexture && performance.now() - started < 8000) {
      await waitFrame();
    }
  }

  hide() {
    this.visible = false;
    if (this.model) this.model.visible = false;
    el.live2dCanvas.classList.remove('live2d-layer-visible');
    el.mosaicLayer.classList.remove('live2d-layer-visible');
    el.fallbackTexture.classList.remove('visible');
    el.motionBadge.textContent = 'Live2D hidden';
    this.stopLipSync();
    this.clearMosaicOverlay();
  }

  setMosaicMode(mode) {
    this.mosaicMode = normalizeMosaicMode(mode);
    if (this.mosaicMode === 'off') {
      this.mosaicStatus = 'off';
      this.clearMosaicOverlay();
    } else {
      this.renderMosaicOverlay();
    }
  }

  setMosaicEnabled(enabled) {
    this.setMosaicMode(enabled ? 'original' : 'off');
  }

  playMotion(name, enabled = true, idle = false) {
    const motion = this.motionMap.get(normalizeKey(name));
    if (!idle) {
      this.currentMotion = name || '';
      el.motionBadge.textContent = name || '';
    }
    if (!this.model || !motion?.data) {
      if (this.resetMotionGroup(name)) return;
      if (!idle) pulseFallback();
      return;
    }
    this.startParameterMotion(motion);
  }

  isSceneMotionName(name) {
    const motion = this.motionMap.get(normalizeKey(name));
    return String(motion?.group || name || '').toLowerCase().startsWith('scene');
  }

  startDefaultIdleMotion() {
    if (!this.model) return;
    const idleMotion = this.findDefaultIdleMotion();
    if (!idleMotion?.data) return;
    this.playMotion(idleMotion.name, true, true);
  }

  findDefaultIdleMotion() {
    const motions = Array.from(new Set(this.motionMap.values()));
    return this.motionMap.get(normalizeKey(L2D_DEFAULT_IDLE_MOTION))
      || motions.find((motion) => motion.group === 'Idle')
      || motions.find((motion) => motion.group === 'Scene' && /_loop$/i.test(motion.name || ''))
      || null;
  }

  startParameterMotion(motion, options = {}) {
    const group = motion.group || motion.name || 'default';
    const generation = (this.motionGeneration.get(group) || 0) + 1;
    this.motionGeneration.set(group, generation);
    const layer = this.ensureParameterLayer(group);

    const duration = Math.max(0.001, Number(motion.data?.Meta?.Duration ?? motion.duration ?? 0.5));
    const motionName = motion.name || fileBase(motion.path);
    const loop = Boolean(
      motion.data?.Meta?.Loop
      || motion.loop
      || /_loop$/i.test(String(motionName || ''))
    );
    const fadeIn = options.settled ? 0 : Math.max(0, Number(motion.fadeInTime ?? 0));
    const started = performance.now() - (options.settled && !loop ? duration*1000 : 0);
    const curves = (motion.data?.Curves || []).filter((curve) => curve.Target === 'Parameter');
    const curveIds = new Set(curves.map((curve) => curve.Id).filter(Boolean));
    const fadeFrom = new Map();
    for (const curve of curves) fadeFrom.set(curve.Id, this.composedParameterValue(curve.Id));
    for (const id of Array.from(layer.keys())) {
      if (!curveIds.has(id) && !options.preserveMissingParameters) layer.delete(id);
    }
    this.lastMotionByGroup.set(group, motion);

    const tick = () => {
      if (!this.model || this.motionGeneration.get(group) !== generation) return;
      const elapsed = (performance.now() - started) / 1000;
      const time = loop ? elapsed % duration : Math.min(elapsed, duration);
      const fadeWeight = fadeIn > 0 ? smoothStep(clamp(elapsed / fadeIn, 0, 1)) : 1;
      for (const curve of curves) {
        const value = evaluateMotionCurve(curve.Segments, time);
        if (value == null) continue;
        const from = fadeFrom.get(curve.Id);
        layer.set(curve.Id, from == null ? value : lerp(from, value, fadeWeight));
      }
      this.applyHeldParameters();
      if (loop || elapsed < duration) requestAnimationFrame(tick);
      else this.startCompanionSceneLoop(motion, generation);
    };

    tick();
  }

  startCompanionSceneLoop(motion, generation) {
    const group = motion.group || motion.name || 'default';
    if (group !== 'Scene' || this.motionGeneration.get(group) !== generation) return;
    const baseName = motion.name || fileBase(motion.path);
    if (!baseName || /_loop$/i.test(baseName)) return;
    const loopMotion = this.motionMap.get(normalizeKey(`${baseName}_loop`));
    if (loopMotion?.data && loopMotion !== motion) {
      this.startParameterMotion(loopMotion, { preserveMissingParameters: true });
    }
  }

  resetStaleMotionParameters(group, nextMotion) {
    const previousMotion = this.lastMotionByGroup.get(group);
    if (!previousMotion?.data || !nextMotion?.data) return;
    const previousIds = this.parameterIdsForMotion(previousMotion);
    if (!previousIds.size) return;
    const nextIds = this.parameterIdsForMotion(nextMotion);
    for (const id of previousIds) {
      if (nextIds.has(id)) continue;
      const value = this.defaultParameterValue(id);
      if (value != null) this.setParameter(id, value);
    }
  }

  parameterIdsForMotion(motion) {
    const ids = new Set();
    for (const curve of motion?.data?.Curves || []) {
      if (curve?.Target === 'Parameter' && curve.Id) ids.add(curve.Id);
    }
    return ids;
  }
  ensureParameterLayer(group) {
    if (!this.parameterLayers.has(group)) this.parameterLayers.set(group, new Map());
    return this.parameterLayers.get(group);
  }

  ensureMotionQueue(group) {
    if (!this.motionQueues.has(group)) {
      const QueueManager = window.PIXI?.live2d?.CubismMotionQueueManager;
      if (!QueueManager) return null;
      this.motionQueues.set(group, new QueueManager());
    }
    return this.motionQueues.get(group);
  }

  createSdkMotion(motion, group, onFinished) {
    const CubismMotion = window.PIXI?.live2d?.CubismMotion;
    if (!CubismMotion || !motion?.data) return null;
    const sdkMotion = CubismMotion.create(this.sdkCompatibleMotionData(motion.data), onFinished);
    const motionName = motion.name || fileBase(motion.path);
    const loop = Boolean(
      motion.data?.Meta?.Loop
      || motion.loop
      || /_loop$/i.test(String(motionName || ''))
    );
    sdkMotion.setIsLoop?.(loop);
    sdkMotion.setIsLoopFadeIn?.(false);
    const fadeIn = Number(motion.fadeInTime ?? motion.FadeInTime);
    const fadeOut = Number(motion.fadeOutTime ?? motion.FadeOutTime);
    if (Number.isFinite(fadeIn) && fadeIn >= 0) sdkMotion.setFadeInTime?.(fadeIn);
    if (Number.isFinite(fadeOut) && fadeOut >= 0) sdkMotion.setFadeOutTime?.(fadeOut);
    const manager = this.model?.internalModel?.motionManager;
    sdkMotion.setEffectIds?.(manager?.eyeBlinkIds || [], manager?.lipSyncIds || []);
    return sdkMotion;
  }

  sdkCompatibleMotionData(data) {
    if (!data?.Curves?.length) return data;
    return {
      ...data,
      Curves: data.Curves.map((curve) => {
        const segments = curve?.Segments;
        if (!Array.isArray(segments) || segments.length < 6) return curve;
        const hasUnityLinearTail = segments[segments.length - 1] === 0 && (segments.length - 2) % 3 === 1;
        return hasUnityLinearTail ? { ...curve, Segments: segments.slice(0, -1) } : curve;
      }),
    };
  }

  updateMotionQueues() {
    const core = this.model?.internalModel?.coreModel;
    if (!core) return;
    const now = this.motionClockSeconds();
    const groups = Array.from(this.motionQueues.keys()).sort((left, right) => {
      const diff = live2dGroupPriority(left) - live2dGroupPriority(right);
      return diff || String(left).localeCompare(String(right));
    });
    for (const group of groups) {
      const queue = this.motionQueues.get(group);
      if (!queue) continue;
      queue.doUpdateMotion(core, now);
      if (queue.isFinished?.()) this.motionQueues.delete(group);
    }
  }

  motionClockSeconds() {
    return performance.now() / 1000;
  }

  ensureParameterHoldLoop() {
    if (this.holdFrame) cancelAnimationFrame(this.holdFrame);
    const tick = () => {
      if (!this.model) {
        this.holdFrame = 0;
        return;
      }
      this.updateLipSync();
      this.applyHeldParameters();
      if (this.mosaicMode !== 'off') this.renderMosaicOverlay();
      this.holdFrame = requestAnimationFrame(tick);
    };
    this.holdFrame = requestAnimationFrame(tick);
  }

  installLive2DUpdateHook() {
    const internal = this.model?.internalModel;
    if (!internal?.on) return;
    this.uninstallLive2DUpdateHook();
    this.live2dMotionUpdateHandler = () => {
      this.updateMotionQueues();
    };
    this.live2dUpdateHandler = () => {
      this.updateLipSync();
      this.applyHeldParameters();
    };
    internal.on('afterMotionUpdate', this.live2dMotionUpdateHandler);
    internal.on('beforeModelUpdate', this.live2dUpdateHandler);
    this.live2dUpdateHookInstalled = true;
  }

  uninstallLive2DUpdateHook() {
    if (this.live2dMotionUpdateHandler) {
      const internal = this.model?.internalModel;
      try { internal?.off?.('afterMotionUpdate', this.live2dMotionUpdateHandler); } catch (_) {}
      try { internal?.removeListener?.('afterMotionUpdate', this.live2dMotionUpdateHandler); } catch (_) {}
    }
    if (this.live2dUpdateHandler) {
      const internal = this.model?.internalModel;
      try { internal?.off?.('beforeModelUpdate', this.live2dUpdateHandler); } catch (_) {}
      try { internal?.removeListener?.('beforeModelUpdate', this.live2dUpdateHandler); } catch (_) {}
    }
    this.live2dMotionUpdateHandler = null;
    this.live2dUpdateHandler = null;
    this.live2dUpdateHookInstalled = false;
  }

  cacheMosaicDrawables() {
    const internal = this.model?.internalModel;
    const ids = internal?.getDrawableIDs?.()
      || internal?.coreModel?.getDrawableIds?.()
      || internal?.coreModel?._model?.drawables?.ids
      || [];
    this.mosaicDrawables = Array.from(ids)
      .map((id, index) => ({ id: String(id), index }))
      .filter((item) => item.id.startsWith('Mosaic_') || item.id.startsWith('MosaicInsted_'))
      .map((item) => ({
        ...item,
        material: item.id.startsWith('MosaicInsted_') ? 'inverted' : 'mosaic',
      }));
    const mosaicCount = this.mosaicDrawables.filter((item) => item.material === 'mosaic').length;
    const invertedCount = this.mosaicDrawables.filter((item) => item.material === 'inverted').length;
    this.mosaicStatus = this.mosaicDrawables.length
      ? `${mosaicCount} Mosaic_ / ${invertedCount} MosaicInsted_ masks`
      : 'no mosaic drawables';
  }

  installMosaicDrawableSuppression() {
    const internal = this.model?.internalModel;
    if (!internal || this.mosaicDrawPatchInstalled || typeof internal.draw !== 'function') return;
    const originalDraw = internal.draw.bind(internal);
    internal.draw = (gl) => {
      this.suppressMosaicDrawables();
      return originalDraw(gl);
    };
    this.mosaicDrawPatchInstalled = true;
  }

  suppressMosaicDrawables() {
    const opacities = this.model?.internalModel?.coreModel?._model?.drawables?.opacities;
    if (!opacities || !this.mosaicDrawables.length) return;
    for (const drawable of this.mosaicDrawables) {
      if (drawable.index >= 0 && drawable.index < opacities.length) opacities[drawable.index] = 0;
    }
  }

  renderMosaicOverlay() {
    const canvas = el.mosaicLayer;
    if (!canvas) return;
    const drawables = this.activeMosaicDrawables();
    if (this.mosaicMode === 'off' || !this.visible || !this.model || !drawables.length) {
      this.clearMosaicOverlay();
      return;
    }

    const dpr = resizeOverlayCanvas(canvas);
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    if (!ctx) return;
    ctx.clearRect(0, 0, canvas.width, canvas.height);

    const source = el.live2dCanvas;
    if (!source?.width || !source?.height) return;
    const block = Math.max(2, Math.floor(Math.min(canvas.width / MOSAIC_PIXEL_DIV_X, canvas.height / MOSAIC_PIXEL_DIV_Y)));
    let drew = false;
    for (const drawable of drawables) {
      const mesh = this.drawableStageMesh(drawable.index, dpr);
      if (!mesh || mesh.rect.width <= 1 || mesh.rect.height <= 1) continue;
      pixelateCanvasMesh(source, canvas, this.mosaicScratch, mesh, block);
      drew = true;
    }
    this.mosaicStatus = drew
      ? `${drawables.length} ${mosaicModeLabel(this.mosaicMode)} masks`
      : 'drawable bounds unavailable';
  }

  activeMosaicDrawables() {
    if (this.mosaicMode === 'off') return [];
    if (this.mosaicMode === 'mosaic') return this.mosaicDrawables.filter((item) => item.material === 'mosaic');
    if (this.mosaicMode === 'inverted') return this.mosaicDrawables.filter((item) => item.material === 'inverted');
    return this.mosaicDrawables;
  }

  drawableStageMesh(index, dpr) {
    if (!window.PIXI?.Point || !this.model?.toGlobal) return null;
    const vertices = this.drawableVertices(index);
    const indices = this.drawableVertexIndices(index);
    if (!vertices?.length || !indices?.length) return null;

    const points = [];
    const canvas = el.mosaicLayer;
    const maxWidth = canvas?.width || 1;
    const maxHeight = canvas?.height || 1;
    let left = Infinity;
    let right = -Infinity;
    let top = Infinity;
    let bottom = -Infinity;
    for (let i = 0; i + 1 < vertices.length; i += 2) {
      const point = this.model.toGlobal(new PIXI.Point(Number(vertices[i]) || 0, Number(vertices[i + 1]) || 0));
      const x = point.x * dpr;
      const y = point.y * dpr;
      points.push({ x, y });
      left = Math.min(left, x);
      right = Math.max(right, x);
      top = Math.min(top, y);
      bottom = Math.max(bottom, y);
    }
    if (!Number.isFinite(left) || !Number.isFinite(top)) return null;

    left = clamp(Math.floor(left) - MOSAIC_PADDING_PX * dpr, 0, maxWidth);
    top = clamp(Math.floor(top) - MOSAIC_PADDING_PX * dpr, 0, maxHeight);
    right = clamp(Math.ceil(right) + MOSAIC_PADDING_PX * dpr, 0, maxWidth);
    bottom = clamp(Math.ceil(bottom) + MOSAIC_PADDING_PX * dpr, 0, maxHeight);
    return {
      points,
      indices: Array.from(indices),
      rect: {
        x: left,
        y: top,
        width: Math.max(0, right - left),
        height: Math.max(0, bottom - top),
      },
    };
  }

  drawableVertices(index) {
    const internal = this.model?.internalModel;
    try {
      const vertices = internal?.getDrawableVertices?.(index);
      if (vertices?.length) return Array.from(vertices);
    } catch (_) {}
    try {
      const vertices = internal?.coreModel?.getDrawableVertices?.(index);
      if (vertices?.length) return Array.from(vertices);
    } catch (_) {}
    return null;
  }

  drawableVertexIndices(index) {
    const core = this.model?.internalModel?.coreModel;
    try {
      const indices = core?.getDrawableVertexIndices?.(index);
      if (indices?.length) return Array.from(indices);
    } catch (_) {}
    try {
      const indices = core?._model?.drawables?.indices?.[index];
      if (indices?.length) return Array.from(indices);
    } catch (_) {}
    return null;
  }

  drawableBounds(index) {
    const internal = this.model?.internalModel;
    if (!internal) return null;
    try {
      if (typeof internal.getDrawableBounds === 'function') {
        const bounds = internal.getDrawableBounds(index, {});
        if (bounds && Number.isFinite(bounds.width) && Number.isFinite(bounds.height)) return bounds;
      }
    } catch (_) {}
    try {
      const vertices = internal.getDrawableVertices?.(index);
      if (!vertices?.length) return null;
      let left = Infinity;
      let right = -Infinity;
      let top = Infinity;
      let bottom = -Infinity;
      for (let i = 0; i + 1 < vertices.length; i += 2) {
        const x = Number(vertices[i]);
        const y = Number(vertices[i + 1]);
        if (!Number.isFinite(x) || !Number.isFinite(y)) continue;
        left = Math.min(left, x);
        right = Math.max(right, x);
        top = Math.min(top, y);
        bottom = Math.max(bottom, y);
      }
      if (!Number.isFinite(left) || !Number.isFinite(top)) return null;
      return { x: left, y: top, width: right - left, height: bottom - top };
    } catch (_) {
      return null;
    }
  }

  drawableStageRect(bounds, dpr) {
    if (!window.PIXI?.Point || !this.model?.toGlobal) return null;
    const p1 = this.model.toGlobal(new PIXI.Point(bounds.x, bounds.y));
    const p2 = this.model.toGlobal(new PIXI.Point(bounds.x + bounds.width, bounds.y + bounds.height));
    const left = Math.min(p1.x, p2.x) - MOSAIC_PADDING_PX;
    const top = Math.min(p1.y, p2.y) - MOSAIC_PADDING_PX;
    const right = Math.max(p1.x, p2.x) + MOSAIC_PADDING_PX;
    const bottom = Math.max(p1.y, p2.y) + MOSAIC_PADDING_PX;
    const maxWidth = el.stage.clientWidth || 1;
    const maxHeight = el.stage.clientHeight || 1;
    const clippedLeft = clamp(left, 0, maxWidth);
    const clippedTop = clamp(top, 0, maxHeight);
    const clippedRight = clamp(right, 0, maxWidth);
    const clippedBottom = clamp(bottom, 0, maxHeight);
    return {
      x: Math.round(clippedLeft * dpr),
      y: Math.round(clippedTop * dpr),
      width: Math.round((clippedRight - clippedLeft) * dpr),
      height: Math.round((clippedBottom - clippedTop) * dpr),
    };
  }

  clearMosaicOverlay() {
    const canvas = el.mosaicLayer;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (ctx) ctx.clearRect(0, 0, canvas.width || 1, canvas.height || 1);
  }

  applyHeldParameters() {
    this.heldParameters.clear();
    const groups = Array.from(this.parameterLayers.keys()).sort((left, right) => {
      const diff = live2dGroupPriority(left) - live2dGroupPriority(right);
      return diff || String(left).localeCompare(String(right));
    });
    for (const group of groups) {
      const layer = this.parameterLayers.get(group);
      if (!layer) continue;
      for (const [id, value] of layer.entries()) {
        if (this.shouldProtectSceneParameter(group, id)) continue;
        this.heldParameters.set(id, value);
      }
    }
    for (const [id, value] of this.heldParameters.entries()) this.setParameter(id, value);
  }

  setParameter(id, value) {
    try {
      const core = this.model?.internalModel?.coreModel;
      if (!core || value == null || !Number.isFinite(Number(value))) return;
      core.setParameterValueById?.(id, this.clampParameterValue(id, Number(value)));
    } catch (_) {}
  }

  clampParameterValue(id, value) {
    const core = this.model?.internalModel?.coreModel;
    if (!core) return value;
    try {
      const index = core.getParameterIndex?.(id);
      if (!Number.isInteger(index) || index < 0) return value;
      const min = core.getParameterMinimumValue?.(index);
      const max = core.getParameterMaximumValue?.(index);
      if (Number.isFinite(min) && Number.isFinite(max)) return clamp(value, min, max);
    } catch (_) {}
    return value;
  }

  isMouthEmotionGroup(group) {
    return normalizeKey(group).startsWith('mouthemotion');
  }

  isMouthParameterId(id) {
    const text = String(id || '');
    return /^ParamMouth/i.test(text)
      || /^Paramtongue$/i.test(text)
      || this.mouthParameterIds.has(text);
  }

  hasParameter(id) {
    return this.actualParameterExists(id);
  }

  actualParameterIds() {
    const core = this.model?.internalModel?.coreModel;
    if (!core) return [];
    const candidates = [
      core._parameterIds,
      core.parameterIds,
      core.parameters?.ids,
      core._parameterIds?.values,
      core._model?.parameters?.ids,
      core.getModel?.()?.parameters?.ids,
    ];
    for (const source of candidates) {
      if (!source) continue;
      if (Array.isArray(source)) return source.map(String);
      if (source instanceof Set) return Array.from(source, String);
      if (typeof source.length === 'number') {
        try { return Array.from(source, String); } catch (_) {}
      }
    }
    return [];
  }

  actualParameterExists(id) {
    const core = this.model?.internalModel?.coreModel;
    if (!core || !id) return false;
    const ids = this.actualParameterIds();
    if (ids.length) return ids.includes(id);
    return this.mouthParameterIds.has(String(id));
  }

  resolveLipSyncParameterId(suffix) {
    const clean = String(suffix || '').trim();
    if (!clean) return '';
    const parameterId = `${L2D_LIP_SYNC.mouthParameterPrefix}${clean}`;
    if (this.actualParameterExists(parameterId)) return parameterId;
    return this.resolveExportedLipSyncParameterId(clean);
  }

  resolveExportedLipSyncParameterId(suffix) {
    const numeric = Number.parseInt(suffix, 10);
    if (!Number.isFinite(numeric) || numeric <= 0) return '';
    const compactId = `${L2D_LIP_SYNC.mouthParameterPrefix}${numeric}`;
    if (this.actualParameterExists(compactId)) return compactId;
    if (this.actualParameterExists(L2D_LIP_SYNC.mouthParameterPrefix)) {
      return L2D_LIP_SYNC.mouthParameterPrefix;
    }
    return '';
  }

  shouldProtectSceneParameter(group, id) {
    if (String(app.story?.id || '') !== '10240100032') return false;
    if (String(group || '') === 'Scene') return false;
    const sceneMotion = this.lastMotionByGroup.get('Scene');
    const sceneName = normalizeKey(sceneMotion?.name || fileBase(sceneMotion?.path));
    if (!/^scene0[2-9](?:loop)?$/.test(sceneName)) return false;
    return /^(?:ParamAngle[XYZ]|ParamBodyAngleZ|ParamHair(?:Front2?|BackR2?|[LR]2?)|Param45)$/.test(String(id || ''));
  }

  composedParameterValue(id, options = {}) {
    const skipGroup = options.skipGroup || '';
    const groups = Array.from(this.parameterLayers.keys()).sort((left, right) => {
      const diff = live2dGroupPriority(left) - live2dGroupPriority(right);
      return diff || String(left).localeCompare(String(right));
    });
    let value = this.defaultParameterValue(id);
    for (const group of groups) {
      if (group === skipGroup || this.shouldProtectSceneParameter(group, id)) continue;
      const layer = this.parameterLayers.get(group);
      if (layer?.has(id)) value = layer.get(id);
    }
    return value;
  }

  lipSyncBaseParameterValue(id) {
    return this.composedParameterValue(id, { skipGroup: L2D_LIP_SYNC.layer });
  }

  currentMouthShapeEntries() {
    const entries = [];
    for (const [group, layer] of this.parameterLayers.entries()) {
      if (group === L2D_LIP_SYNC.layer || !layer) continue;
      const isMouthGroup = normalizeKey(group).startsWith('mouthemotion');
      for (const [id, value] of layer.entries()) {
        const isNamedMouthShape = /^ParamMouthForm/i.test(id) || /^Paramtongue$/i.test(id);
        const isMouthGroupShape = isMouthGroup && !/^ParamMouthOpenY\d*$/i.test(id);
        if (isNamedMouthShape || isMouthGroupShape) entries.push([id, Number(value) || 0]);
      }
    }
    return entries;
  }

  currentMouthFormIntensity() {
    return this.currentMouthShapeEntries()
      .reduce((intensity, [, value]) => Math.max(intensity, Math.abs(value)), 0);
  }

  disableSdkIdleMotion() {
    const motionManager = this.model?.internalModel?.motionManager;
    if (!motionManager) return;
    try { motionManager.stopAllMotions?.(); } catch (_) {}
    try { motionManager._stopAllMotions?.(); } catch (_) {}
    if (motionManager.groups) {
      delete motionManager.groups.idle;
      delete motionManager.groups.Idle;
    }
    if (motionManager.definitions) {
      motionManager.definitions.Idle = [];
      motionManager.definitions.idle = [];
    }
    if (motionManager.motionGroups) {
      motionManager.motionGroups.Idle = [];
      motionManager.motionGroups.idle = [];
    }
    if (motionManager.state) {
      motionManager.state.currentGroup = '';
      motionManager.state.currentIndex = -1;
      motionManager.state.currentPriority = 0;
      motionManager.state.reservePriority = 0;
    }
    motionManager.playing = false;
  }

  disableSdkNaturalMotion() {
    const internalModel = this.model?.internalModel;
    if (!internalModel) return;
    try { internalModel.updateNaturalMovements = () => {}; } catch (_) {}
    try { internalModel.updateFocus = () => {}; } catch (_) {}
    try { internalModel.breath = null; } catch (_) {}
    try {
      if (internalModel.focusController) {
        internalModel.focusController.update = () => {};
        internalModel.focusController.x = 0;
        internalModel.focusController.y = 0;
      }
    } catch (_) {}
  }

  defaultParameterValue(id) {
    const core = this.model?.internalModel?.coreModel;
    if (!core) return null;
    try {
      const index = core.getParameterIndex?.(id);
      if (Number.isInteger(index) && index >= 0) return core.getParameterDefaultValue(index);
    } catch (_) {}
    try {
      return core.getParameterValueById?.(id);
    } catch (_) {
      return null;
    }
  }

  currentParameterValue(id) {
    const core = this.model?.internalModel?.coreModel;
    if (!core) return this.defaultParameterValue(id);
    try {
      return core.getParameterValueById?.(id);
    } catch (_) {
      return this.defaultParameterValue(id);
    }
  }

  resetMotionGroup(name) {
    const text = String(name || '');
    if (!/Reset$/i.test(text)) return false;
    const prefix = normalizeKey(text.replace(/Reset$/i, ''));
    if (!prefix) return false;
    const knownGroups = new Set([
      ...this.parameterLayers.keys(),
      ...this.lastMotionByGroup.keys(),
    ]);
    const groups = Array.from(knownGroups).filter((group) => {
      const key = normalizeKey(group);
      return key === prefix || key.startsWith(prefix);
    });
    let resetAny = false;
    for (const group of groups) {
      const ids = new Set([
        ...(this.groupParameterIds.get(group) || []),
        ...(this.parameterLayers.get(group)?.keys() || []),
      ]);
      if (!ids.size) {
        this.parameterLayers.delete(group);
        this.lastMotionByGroup.delete(group);
        resetAny = true;
        continue;
      }
      this.motionGeneration.set(group, (this.motionGeneration.get(group) || 0) + 1);
      this.motionQueues.get(group)?.stopAllMotions?.();
      this.motionQueues.delete(group);
      const lastMotion = this.lastMotionByGroup.get(group);
      const fadeOut = Math.max(0, Number(lastMotion?.fadeOutTime ?? 0.2));
      this.fadeLayerToDefaults(group, ids, fadeOut);
      resetAny = true;
    }
    return resetAny;
  }
  fadeLayerToDefaults(group, ids, seconds) {
    const generation = this.motionGeneration.get(group) || 0;
    const layer = this.ensureParameterLayer(group);
    const started = performance.now();
    const startValues = new Map();
    const targetValues = new Map();
    for (const id of ids) {
      startValues.set(id, layer.has(id) ? layer.get(id) : this.currentParameterValue(id));
      targetValues.set(id, this.defaultParameterValue(id));
    }
    const tick = () => {
      if (!this.model || this.motionGeneration.get(group) !== generation) return;
      const elapsed = (performance.now() - started) / 1000;
      const weight = seconds > 0 ? smoothStep(clamp(elapsed / seconds, 0, 1)) : 1;
      for (const id of ids) {
        const target = targetValues.get(id);
        if (target == null) layer.delete(id);
        else layer.set(id, lerp(startValues.get(id) ?? target, target, weight));
      }
      if (weight < 1) {
        requestAnimationFrame(tick);
      } else {
        this.parameterLayers.delete(group);
        this.lastMotionByGroup.delete(group);
        this.applyHeldParameters();
      }
    };
    tick();
  }

  stopMotionGroupForName(name) {
    const motion = this.motionMap.get(normalizeKey(name));
    const group = motion?.group || String(name || '').replace(/Reset$/i, '');
    if (!group) return false;
    this.motionGeneration.set(group, (this.motionGeneration.get(group) || 0) + 1);
    this.motionQueues.get(group)?.stopAllMotions?.();
    this.motionQueues.delete(group);
    this.parameterLayers.delete(group);
    return true;
  }

  setLipSyncMode(mode) {
    const key = normalizeKey(mode || 'multi');
    this.lipSyncModeMulti = key === 'multi' || key === 'on' || key === 'true' || key === '1';
  }

  playLipSync(voiceId, useMultiCharacterLipSync = true) {
    const suffix = extractLive2DVoiceSuffix(voiceId);
    if (!suffix) {
      this.stopLipSync();
      return;
    }
    const parameterId = this.resolveLipSyncParameterId(suffix);
    if (!parameterId) {
      this.stopLipSync();
      return;
    }
    const previous = this.lipSync?.parameterId;
    if (previous) this.clearLipSyncParameter(previous);
    this.lipSync = {
      voiceId,
      suffix,
      parameterId,
      useMultiCharacterLipSync,
      mouseY: 0,
      mouseTargetY: 0,
      waitingSec: 0,
      audioPlayTime: 0,
      lastNow: performance.now(),
    };
    this.ensureParameterLayer(L2D_LIP_SYNC.layer);
  }

  stopLipSync() {
    if (this.lipSync?.parameterId) this.clearLipSyncParameter(this.lipSync.parameterId);
    this.lipSync = null;
    this.parameterLayers.delete(L2D_LIP_SYNC.layer);
    this.applyHeldParameters();
  }

  clearLipSyncParameter(parameterId) {
    const layer = this.parameterLayers.get(L2D_LIP_SYNC.layer);
    if (!layer) return;
    layer.delete(parameterId);
  }

  updateLipSync() {
    const state = this.lipSync;
    if (!state?.useMultiCharacterLipSync || !state.suffix) return;
    const now = performance.now();
    const dt = Math.max(0, (now - state.lastNow) / 1000);
    state.lastNow = now;
    state.audioPlayTime += dt;

    const voiceLength = app.controller?.sound?.currentVoiceLengthSeconds?.() || 0;
    const voiceTime = app.controller?.sound?.currentVoiceTimeSeconds?.() || state.audioPlayTime;
    const nearEnd = voiceLength > 0 && voiceTime > voiceLength - L2D_LIP_SYNC.blendModeSwitchTimeBeforeEnd;
    const layer = this.ensureParameterLayer(L2D_LIP_SYNC.layer);
    if (nearEnd) {
      layer.delete(state.parameterId);
      return;
    }

    if (state.waitingSec >= L2D_LIP_SYNC.targetWaitSec) {
      state.waitingSec = 0;
      state.mouseTargetY = app.controller?.sound?.currentVoiceMouthOpening?.() || 0;
    } else {
      const t = L2D_LIP_SYNC.targetWaitSec > 0 ? clamp(state.waitingSec / L2D_LIP_SYNC.targetWaitSec, 0, 1) : 1;
      state.mouseY = lerp(state.mouseY, state.mouseTargetY, t);
    }
    state.waitingSec += dt;
    state.mouseY = Math.max(0, state.mouseY);
    if (this.actualParameterExists(state.parameterId)) {
      const baseValue = Number(this.lipSyncBaseParameterValue(state.parameterId)) || 0;
      layer.set(state.parameterId, Math.max(baseValue, state.mouseY));
    }
    else layer.delete(state.parameterId);
  }

  fit() {
    if (!this.model) return;
    const w = el.stage.clientWidth || 1;
    const h = el.stage.clientHeight || 1;
    this.app?.renderer?.resize?.(w, h);

    if (app.aspect169) {
      const internal = this.model.internalModel;
      const canvasWidth = Number(internal?.originalWidth);
      const canvasHeight = Number(internal?.originalHeight);
      if (Number.isFinite(canvasWidth) && canvasWidth > 0 &&
          Number.isFinite(canvasHeight) && canvasHeight > 0) {
        const frame = this.fullscreenFrame();
        const scale = Math.max(frame.width / canvasWidth, frame.height / canvasHeight);
        this.model.scale.set(scale);
        this.model.x = frame.left + (frame.width - canvasWidth * scale) * 0.5;
        this.model.y = frame.top + (frame.height - canvasHeight * scale) * 0.5;
        this.updateCanvasClip();
        this.renderMosaicOverlay();
        return;
      }
    }

    const previousScaleX = this.model.scale?.x || 1;
    const previousScaleY = this.model.scale?.y || previousScaleX;
    this.model.scale?.set?.(1);
    let bounds = null;
    try {
      bounds = this.model.getLocalBounds?.();
    } catch (_) {
      bounds = null;
    }
    if (!bounds || !Number.isFinite(bounds.width) || !Number.isFinite(bounds.height) || bounds.width <= 0 || bounds.height <= 0) {
      bounds = {
        x: 0,
        y: 0,
        width: Math.max(1, this.model.width / previousScaleX),
        height: Math.max(1, this.model.height / previousScaleY),
      };
    }
    const scale = Math.min(w / Math.max(1, bounds.width), h / Math.max(1, bounds.height)) * 0.98;
    const scaleX = scale * LIVE2D_STAGE_SCALE_X;
    this.model.scale.set(scaleX, scale);
    this.model.x = w * 0.5 - (bounds.x + bounds.width * 0.5) * scaleX;
    this.model.y = h * 0.98 - (bounds.y + bounds.height) * scale;
    this.updateCanvasClip();
    this.renderMosaicOverlay();
  }
}

class NovelModelAsync {
  constructor() {
    this.reset();
  }

  reset() {
    this.pending = [];
    this.nextId = 1;
  }

  begin(tag, mode, commandName) {
    const item = {
      id: this.nextId,
      tag: tag || '',
      mode: mode || 'CONT',
      commandName: commandName || '',
      canceled: false,
      promise: null,
    };
    this.nextId += 1;
    this.pending.push(item);
    return item;
  }

  track(item, promise) {
    item.promise = Promise.resolve(promise)
      .catch((error) => {
        setStatus(`async command failed: ${error?.message || error}`, true);
      })
      .finally(() => {
        this.pending = this.pending.filter((entry) => entry !== item);
      });
    return item.promise;
  }

  isActive(item) {
    return !!item && !item.canceled && this.pending.includes(item);
  }

  wait(tag = '') {
    const key = String(tag || '').toLowerCase();
    const promises = this.pending
      .filter((entry) => !key || String(entry.tag).toLowerCase() === key)
      .map((entry) => entry.promise);
    return promises.length ? Promise.allSettled(promises) : Promise.resolve();
  }

  removeEndCommand() {
    this.pending = this.pending.filter((entry) => !entry.ended);
  }

  cancel(tag = '') {
    const key = String(tag || '').toLowerCase();
    for (const entry of this.pending) {
      if (!key || String(entry.tag).toLowerCase() === key) entry.canceled = true;
    }
    if (!key) this.pending = [];
    else this.pending = this.pending.filter((entry) => String(entry.tag).toLowerCase() !== key);
  }

  skip(tag = '') {
    this.removeEndCommand();
    this.cancel(tag);
  }

  stop(tag = '') {
    this.removeEndCommand();
    this.cancel(tag);
  }

  pendingLabels() {
    return this.pending.map((entry) => `${entry.mode}:${entry.tag || '(untagged)'}#${entry.id}`);
  }
}

class NovelCommandRegistry {
  constructor() {
    this.commands = new Map();
  }

  register(name, command) {
    this.commands.set(name.toLowerCase(), command);
    return this;
  }

  async execute(context, rawCommand) {
    const name = String(rawCommand.command || '').toLowerCase();
    const command = this.commands.get(name) || this.commands.get(baseCommandName(name)) || new NoopCommand();
    return command.execute(context, rawCommand, new NovelArguments(rawCommand));
  }
}

class NovelCommandBase {
  async execute(context, command, args) {
    return this.onExecute(context, command, args);
  }

  async onExecute() {
    return undefined;
  }
}

class NovelCommandAsyncBase extends NovelCommandBase {
  async runAsync(context, command, options, action) {
    if (context.defer && !isImmediateDelay(options.delay)) return context.defer(command,options);
    if (context.replaying) {
      await action();
      return undefined;
    }

    const item = context.models.async.begin(options.tag, options.mode, command.command);
    const task = (async () => {
      if (!isImmediateDelay(options.delay)) await waitAsyncSeconds(options.delay, context.asyncToken);
      await this.runAsyncAction(context, options, action, item);
    })();
    context.models.async.track(item, task);
    return undefined;
  }

  async runAsyncAction(context, options, action, asyncItem) {
    if (!context.models.async.isActive(asyncItem)) return;
    if (context.asyncToken !== app.asyncToken) return;
    await action();
    if (!context.models.async.isActive(asyncItem)) return;
    context.models.scene.render();
    updateInspectors();
    if (options.duration > 0) await waitAsyncSeconds(options.duration, context.asyncToken);
    if (context.models.async.isActive(asyncItem)) asyncItem.ended = true;
  }

  asyncOptions(args, asyncCodeIndex, delayIndex, tagIndex = -1, duration = 0) {
    return {
      mode: parseAsyncMode(args.string(asyncCodeIndex, 'CONT')),
      delay: args.float(delayIndex, 0),
      tag: tagIndex > 0 ? args.string(tagIndex, '') : '',
      duration,
    };
  }
}

class NoopCommand extends NovelCommandBase {}

class LabelCommand extends NovelCommandBase {
  async onExecute(context, command) {
    context.models.scene.state.currentLabel = command.label || command.rawCommand?.replace(/^:/, '');
  }
}

class LabelJumpCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const label = args.string(1);
    const jumpIndex = context.player.labels.get(label.toLowerCase());
    return jumpIndex == null || context.replaying ? undefined : { jumpIndex };
  }
}

class PlotCommand extends NovelCommandBase {}

class EndOfCommand extends NovelCommandBase {}

class WaitCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    if (!context.replaying) await waitSeconds(args.float(1, 0), context.token);
  }
}

class WaitOrClickCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(1, 0);
    if (!context.replaying && seconds > 0) await waitSeconds(seconds, context.token);
  }
}

class AsyncWaitCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    if (context.replaying) return;
    const value = args.string(1);
    await context.models.async.wait(value);
  }
}

class AsyncSkipWaitCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.async.skip(args.string(1, ''));
  }
}

class AsyncStopWaitCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.async.stop(args.string(1, ''));
  }
}

class CleanAllCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.message.reset();
    context.models.screen.reset();
    context.models.scene.reset();
    context.models.async.reset();
  }
}

class CleanSkipCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.message.reset();
    context.models.screen.clearSkipArtifacts();
  }
}

class MessageCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const speaker = command.speaker || args.string(1);
    const text = command.message || args.string(2);
    const voiceCue = context.models.sound.consumeMessageVoice(command.voice || args.string(4));
    context.models.live2d.stopLipSync();
    context.models.message.show(speaker, text, voiceCue);
    
    if (window._liveChannels) delete window._liveChannels['voice'];

    if (voiceCue) {
      if (!context.replaying) {
        const voiceFactor = window.app?.config?.voiceVolume ?? 1.0;
        context.models.sound.play(voiceCue, 'voice', 'voice', { volume: voiceFactor });
        window._liveChannels = window._liveChannels || {};
        window._liveChannels['voice'] = {
          type: 'voice',
          origVolume: 1.0, 
          soundModel: context.models.sound
        };
      }
      context.models.live2d.playLipSync(voiceCue, context.models.live2d.lipSyncModeMulti);
    } else {
      context.models.live2d.stopLipSync();
    }
    return { pauseOnText: true };
  }
}

class L2DMessageCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const speaker = command.speaker || args.string(1);
    const text = command.message || args.string(2);
    const voiceCue = context.models.sound.consumeMessageVoice(command.voice || args.string(4));
    context.models.message.show(speaker, text, voiceCue);
    
    if (window._liveChannels) delete window._liveChannels['voice'];

    if (voiceCue) {
      if (!context.replaying) {
        const voiceFactor = window.app?.config?.voiceVolume ?? 1.0;
        context.models.sound.play(voiceCue, 'voice', 'voice', { volume: voiceFactor });
        window._liveChannels = window._liveChannels || {};
        window._liveChannels['voice'] = {
          type: 'voice',
          origVolume: 1.0, 
          soundModel: context.models.sound
        };
      }
      context.models.live2d.playLipSync(voiceCue, context.models.live2d.lipSyncModeMulti);
    } else {
      context.models.live2d.stopLipSync();
    }
    return { pauseOnText: true };
  }
}

class L2DLipSyncModeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.live2d.setLipSyncMode(args.string(1, 'multi'));
  }
}

class VoiceCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.sound.queueVoice(args.string(1), args.on(2, true));
  }
}

class VoiceStopCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.sound.stopVoiceAll();
    context.models.live2d.stopLipSync();
  }
}

class LoadVoiceCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const scriptId = args.string(1);
    if (!scriptId) return;
    context.models.sound.preloadCue(scriptId);
  }
}

class DotMessageCommand extends MessageCommand {}
class MessageTextCenterCommand extends MessageCommand {}

class MessageTextUnderCommand extends MessageTextCenterCommand {}

class TitleCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.message.show('', command.message || args.string(1));
    return { pauseOnText: true };
  }
}

class WindowCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const visible = args.on(1, false);
    const seconds = args.float(2, .5);
    context.models.message.setWindow(visible, seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class UiVisibleCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    document.body.dataset.uiVisible = String(args.on(1, true));
  }
}

class AdultUiCommand extends UiVisibleCommand {}
class MessageTextWindowCommand extends WindowCommand {}
class LineworkCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.screen.state.linework = { on: args.on(1, true), color: args.string(2), style: args.string(3), seconds: args.float(4, 0) };
  }
}

class FadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.screen.fade(args.string(1, 'In'), args.string(2, 'Black'), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    const options = this.asyncOptions(args, 4, 5, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.fade(args.string(1, 'In'), args.string(2, 'Black'), seconds);
    });
  }
}

class CrossFadeReadyCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.screen.captureCrossFade();
  }
}

class AsyncCrossFadeReadyCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 1, 2, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.captureCrossFade();
    });
  }
}

class CrossFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(1, .5);
    context.models.screen.crossFade(context.replaying ? 0 : seconds, args.float(2, 0), args.float(3, 0), args.float(4, 1), args.float(5, 1));
    if (!context.replaying) await waitSeconds(seconds, context.token);
    context.models.screen.clearCrossFade();
  }
}

class AsyncCrossFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(1, .5);
    const options = this.asyncOptions(args, 6, 7, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.crossFade(context.replaying ? 0 : seconds, args.float(2, 0), args.float(3, 0), args.float(4, 1), args.float(5, 1));
      if (!context.replaying) await waitAsyncSeconds(seconds, context.asyncToken);
      context.models.screen.clearCrossFade();
    });
  }
}

class ColorFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(1, 1);
    context.models.screen.colorFade(seconds, args.float(2, 0), args.float(3, 0), args.float(4, 0), args.float(5, 0), args.float(6, 0));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncColorFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(1, 1);
    const options = this.asyncOptions(args, 7, 8, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.colorFade(seconds, args.float(2, 0), args.float(3, 0), args.float(4, 0), args.float(5, 0), args.float(6, 0));
    });
  }
}

class TransitionFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, .5);
    context.models.screen.transitionFade(args.string(1, ''), args.string(2, 'Out'), args.string(3, 'Black'), context.replaying ? 0 : seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncTransitionFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, .5);
    const options = this.asyncOptions(args, 5, 6, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.transitionFade(args.string(1, ''), args.string(2, 'Out'), args.string(3, 'Black'), context.replaying ? 0 : seconds);
    });
  }
}

class TransitionCrossFadeReadyCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.screen.captureTransitionCrossFade();
  }
}

class AsyncTransitionCrossFadeReadyCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 1, 2, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.captureTransitionCrossFade();
    });
  }
}

class TransitionCrossFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, .5);
    context.models.screen.transitionCrossFade(args.string(1, ''), context.replaying ? 0 : seconds);
    if (!context.replaying) {
      await waitSeconds(seconds, context.token);
      context.models.screen.clearTransitionCrossFade();
    }
  }
}

class AsyncTransitionCrossFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, .5);
    const options = this.asyncOptions(args, 3, 4, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.transitionCrossFade(args.string(1, ''), context.replaying ? 0 : seconds);
      if (!context.replaying) await waitAsyncSeconds(seconds, context.asyncToken);
      context.models.screen.clearTransitionCrossFade();
    });
  }
}

class BlurCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.screen.blur(args.on(1, false), args.string(2, ''), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncBlurCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    const options = this.asyncOptions(args, 4, 5, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.blur(args.on(1, false), args.string(2, ''), seconds);
    });
  }
}

class ScreenEffectCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.screen.screenEffect(args.string(1), args.on(2, false), seconds, args.float(4, 1));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncScreenEffectCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    const options = this.asyncOptions(args, 5, 6, 1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.screen.screenEffect(args.string(1), args.on(2, false), seconds, args.float(4, 1));
    });
  }
}

class Live2DInitCommand extends NovelCommandBase {
  async onExecute() {
    // Original command loads the R18 Live2D voice cue sheet and does not show the model.
  }
}

class L2DShowCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.live2d.show(args.string(1, command.model || LIVE2D_TAG));
    if (!context.replaying) await context.models.live2d.waitLoadComplete(context.token);
  }
}

class L2DHideCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.live2d.hide();
  }
}

class L2DMotionCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const motion = args.string(1, command.motion || '');
    const enabled = args.on(2, true);
    context.models.live2d.playMotion(motion, enabled);
  }
}

class AsyncL2DMotionCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const motion = args.string(1);
    const enabled = args.on(2, true);
    const options = this.asyncOptions(args, 3, 4);
    return this.runAsync(context, command, options, async () => {
      context.models.live2d.playMotion(motion, enabled);
    });
  }
}

class AsyncL2DHideCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 1, 2);
    return this.runAsync(context, command, options, async () => context.models.live2d.hide());
  }
}

class BgmPlayCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgm');
    const cue = args.string(2, command.cue || '');
    const fadeInSeconds = args.float(3, .75);
    const volume = args.float(4, 1);
    const endActionOn = args.on(5, true);
    if (context.replaying && !endActionOn) return;
    if (!cue) {
      context.models.sound.fadeChannel('bgm', tag, 0, 0);
      if (window._liveChannels) delete window._liveChannels[tag];
      return;
    }
    if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
      window._liveChannels[tag].origVolume = volume;
      const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
      const targetVolume = volume * bgmFactor;
      
      try {
        const soundModel = context.models.sound;
        if (typeof soundModel.fadeChannel === 'function') {
          soundModel.fadeChannel('bgm', tag, targetVolume, 0);
        } else if (typeof soundModel.fade === 'function') {
          soundModel.fade(tag, targetVolume, 0);
        }
        
        const ch = soundModel.channels?.[tag] || soundModel[tag];
        if (ch) ch.volume = targetVolume;
      } catch(e) {
      }
      
      return;
    }
    const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
    const finalVolume = volume * bgmFactor;
    context.models.sound.play(cue, 'bgm', tag, {
      volume: finalVolume,
      fadeInSeconds,
      loop: true,
    });
    window._liveChannels = window._liveChannels || {};
    window._liveChannels[tag] = {
      type: 'bgm',
      currentCue: cue,       
      origVolume: volume,
      soundModel: context.models.sound 
    };
  }
}

class AsyncBgmPlayCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgm');
    const cue = args.string(2, command.cue || '');
    const fadeInSeconds = args.float(3, .75);
    const volume = args.float(4, 1);
    const endActionOn = args.on(5, true);
    const options = this.asyncOptions(args, 6, 7);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      if (!cue) {
        context.models.sound.fadeChannel('bgm', tag, 0, 0);
        if (window._liveChannels) delete window._liveChannels[tag];
        return;
      }
      if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
        window._liveChannels[tag].origVolume = volume;
        const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
        const targetVolume = volume * bgmFactor;
        
        try {
          const soundModel = context.models.sound;
          if (typeof soundModel.fadeChannel === 'function') {
            soundModel.fadeChannel('bgm', tag, targetVolume, 0);
          } else if (typeof soundModel.fade === 'function') {
            soundModel.fade(tag, targetVolume, 0);
          }
          const ch = soundModel.channels?.[tag] || soundModel[tag];
          if (ch) ch.volume = targetVolume;
        } catch(e) {
        }
        return;
      }
      const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
      const finalVolume = volume * bgmFactor;
      context.models.sound.play(cue, 'bgm', tag, { 
        volume: finalVolume, 
        fadeInSeconds, 
        loop: true 
      });
      window._liveChannels = window._liveChannels || {};
      window._liveChannels[tag] = {
        type: 'bgm',
        currentCue: cue,
        origVolume: volume,
        soundModel: context.models.sound
      };
    });
  }
}

class BgmPlayWorkunitCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgm');
    const workunit = args.string(2, '');
    const acbFile = args.string(3, '');
    const cue = args.string(4, command.cue || '');
    const fadeInSeconds = args.float(5, .75);
    const volume = args.float(6, 1);
    const endActionOn = args.on(7, true);
    if (context.replaying && !endActionOn) return;
    if (!workunit || !acbFile || !cue) {
      context.models.sound.fadeChannel('bgm', tag, 0, 0);
      if (window._liveChannels) delete window._liveChannels[tag];
      return;
    }
    if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
      window._liveChannels[tag].origVolume = volume;
      const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
      const targetVolume = volume * bgmFactor;
      
      try {
        const soundModel = context.models.sound;
        if (typeof soundModel.fadeChannel === 'function') {
          soundModel.fadeChannel('bgm', tag, targetVolume, 0);
        } else if (typeof soundModel.fade === 'function') {
          soundModel.fade(tag, targetVolume, 0);
        }
        const ch = soundModel.channels?.[tag] || soundModel[tag];
        if (ch) ch.volume = targetVolume;
      } catch(e) {
      }
      return;
    }
    const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
    const finalVolume = volume * bgmFactor;
    context.models.sound.play(cue, 'bgm', tag, { volume: finalVolume, fadeInSeconds, loop: true });
    window._liveChannels = window._liveChannels || {};
    window._liveChannels[tag] = {
      type: 'bgm',
      currentCue: cue,
      origVolume: volume,
      soundModel: context.models.sound
    };
  }
}

class AsyncBgmPlayWorkunitCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgm');
    const workunit = args.string(2, '');
    const acbFile = args.string(3, '');
    const cue = args.string(4, command.cue || '');
    const fadeInSeconds = args.float(5, .75);
    const volume = args.float(6, 1);
    const endActionOn = args.on(7, true);
    const options = this.asyncOptions(args, 8, 9);
    
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      if (!workunit || !acbFile || !cue) {
        context.models.sound.fadeChannel('bgm', tag, 0, 0);
        if (window._liveChannels) delete window._liveChannels[tag];
        return;
      }
      if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
        window._liveChannels[tag].origVolume = volume;
        const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
        const targetVolume = volume * bgmFactor;
        
        try {
          const soundModel = context.models.sound;
          if (typeof soundModel.fadeChannel === 'function') {
            soundModel.fadeChannel('bgm', tag, targetVolume, 0);
          } else if (typeof soundModel.fade === 'function') {
            soundModel.fade(tag, targetVolume, 0);
          }
          const ch = soundModel.channels?.[tag] || soundModel[tag];
          if (ch) ch.volume = targetVolume;
        } catch(e) {
        }
        return;
      }
      const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
      const finalVolume = volume * bgmFactor;
      context.models.sound.play(cue, 'bgm', tag, { volume: finalVolume, fadeInSeconds, loop: true });
      window._liveChannels = window._liveChannels || {};
      window._liveChannels[tag] = {
        type: 'bgm',
        currentCue: cue,
        origVolume: volume,
        soundModel: context.models.sound
      };
    });
  }
}

class BgmFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    if (context.replaying && !args.on(4, true)) return;
    context.models.sound.fadeChannel('bgm', args.string(1, 'bgm'), args.float(3, 1), args.float(2, .75));
  }
}

class AsyncBgmFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgm');
    const seconds = args.float(2, .75);
    const volume = args.float(3, 1);
    const endActionOn = args.on(4, true);
    const options = this.asyncOptions(args, 5, 6);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      context.models.sound.fadeChannel('bgm', tag, volume, seconds);
    });
  }
}

class BgmStopCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, '');
    if (context.replaying && !args.on(3, true)) return;
    if (!tag) return;
    context.models.sound.fadeChannel('bgm', isAllTag(tag) ? '' : tag, 0, args.float(2, .75));
  }
}

class AsyncBgmStopCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, '');
    const seconds = args.float(2, .75);
    const endActionOn = args.on(3, true);
    const options = this.asyncOptions(args, 4, 5);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      if (tag) context.models.sound.fadeChannel('bgm', isAllTag(tag) ? '' : tag, 0, seconds);
    });
  }
}

class BgvPlayCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'bgv');
    const cue = args.string(2, command.cue || '');
    const volume = args.float(3, 0);
    const highlight = args.on(4, false);
    if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
      window._liveChannels[tag].origVolume = volume;
      const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
      const targetVolume = volume * bgmFactor; 
      try {
        const soundModel = context.models.sound;
        if (typeof soundModel.fadeChannel === 'function') {
          soundModel.fadeChannel('bgv', tag, targetVolume, 0);
        }
        const ch = soundModel.channels?.[tag] || soundModel[tag];
        if (ch) ch.volume = targetVolume;
      } catch(e) {}
      return;
    }
    const bgmFactor = window.app?.config?.bgmVolume ?? 1.0;
    const baseVolume = highlight ? 0 : volume;
    const finalVolume = baseVolume * bgmFactor;
    context.models.sound.play(cue, 'bgv', tag, {
      volume: finalVolume,
      loop: false,
    });
    if (highlight) {
      context.models.sound.fadeChannel('bgv', tag, volume * bgmFactor, 0);
    }
    window._liveChannels = window._liveChannels || {};
    window._liveChannels[tag] = {
      type: 'bgm', 
      currentCue: cue,
      origVolume: volume,
      soundModel: context.models.sound
    };
  }
}

class BgvFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.sound.fadeChannel('bgv', args.string(1, 'bgv'), args.float(3, 1), args.float(2, .75));
  }
}

class BgvStopCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.sound.fadeStop('bgv', args.string(1, ''), args.float(2, .75));
  }
}

class SePlayCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'se');
    const cue = args.string(2, command.cue || '');
    const fadeInSeconds = args.float(3, .75);
    const volume = args.float(4, 1);
    if (context.replaying) return;

    if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
      window._liveChannels[tag].origVolume = volume;
      const seFactor = window.app?.config?.seVolume ?? 1.0;
      const targetVolume = volume * seFactor;
      try {
        const soundModel = context.models.sound;
        if (typeof soundModel.fadeChannel === 'function') {
          soundModel.fadeChannel('se', tag, targetVolume, 0);
        } else if (typeof soundModel.fade === 'function') {
          soundModel.fade(tag, targetVolume, 0);
        }
        const ch = soundModel.channels?.[tag] || soundModel[tag];
        if (ch) ch.volume = targetVolume;
      } catch(e) {}
      return;
    }
    const seFactor = window.app?.config?.seVolume ?? 1.0;
    context.models.sound.play(cue, 'se', tag, { volume: volume * seFactor, fadeInSeconds });
    window._liveChannels = window._liveChannels || {};
    window._liveChannels[tag] = {
      type: 'se',
      currentCue: cue,
      origVolume: volume,
      soundModel: context.models.sound
    };
  }
}

class AsyncSePlayCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'se');
    const cue = args.string(2, command.cue || '');
    const fadeInSeconds = args.float(3, .75);
    const volume = args.float(4, 1);
    const options = this.asyncOptions(args, 5, 6);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying) return;

      if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
        window._liveChannels[tag].origVolume = volume;
        const seFactor = window.app?.config?.seVolume ?? 1.0;
        const targetVolume = volume * seFactor;
        try {
          const soundModel = context.models.sound;
          if (typeof soundModel.fadeChannel === 'function') {
            soundModel.fadeChannel('se', tag, targetVolume, 0);
          } else if (typeof soundModel.fade === 'function') {
            soundModel.fade(tag, targetVolume, 0);
          }
          const ch = soundModel.channels?.[tag] || soundModel[tag];
          if (ch) ch.volume = targetVolume;
        } catch(e) {}
        return;
      }

      const seFactor = window.app?.config?.seVolume ?? 1.0;
      context.models.sound.play(cue, 'se', tag, { volume: volume * seFactor, fadeInSeconds });

      window._liveChannels = window._liveChannels || {};
      window._liveChannels[tag] = {
        type: 'se',
        currentCue: cue,
        origVolume: volume,
        soundModel: context.models.sound
      };
    });
  }
}

class SeFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    if (context.replaying && !args.on(4, true)) return;
    context.models.sound.fadeChannel('se', args.string(1, 'se'), args.float(3, 1), args.float(2, .75));
  }
}

class AsyncSeFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'se');
    const seconds = args.float(2, .75);
    const volume = args.float(3, 1);
    const endActionOn = args.on(4, true);
    const options = this.asyncOptions(args, 5, 6);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      context.models.sound.fadeChannel('se', tag, volume, seconds);
    });
  }
}

class SeStopCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    if (context.replaying && !args.on(3, true)) return;
    context.models.sound.fadeStop('se', args.string(1, ''), args.float(2, .75));
  }
}

class AsyncSeStopCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, '');
    const seconds = args.float(2, .75);
    const endActionOn = args.on(3, true);
    const options = this.asyncOptions(args, 4, 5);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying && !endActionOn) return;
      context.models.sound.fadeStop('se', tag, seconds);
    });
  }
}

class CharaloadCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    await context.models.scene.loadCharacter(args.string(1, 'chara'), args.string(2), args.string(3));
  }
}

class CharaFaceCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.faceCharacter(args.string(1), args.string(2));
  }
}

class CharaPoseCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.poseCharacter(args.string(1), Number.parseInt(args.string(2, '0'), 10) || 0);
  }
}

class CharaMoveCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const moveType = args.string(2, 'Set');
    const seconds = normalizeCharaMoveType(moveType) === 'set' ? 0 : args.float(5, 1);
    context.models.scene.moveCharacter(args.string(1), moveType, args.string(3), args.float(4, 0), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaScaleCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 0);
    context.models.scene.scaleCharacter(args.string(1), args.float(2, 1), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaShowCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, .25);
    context.models.scene.showCharacter(args.string(1), seconds, 1);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaShowAlphaCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, .25);
    context.models.scene.showCharacter(args.string(1), seconds, args.float(2, 1));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaHideCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, .25);
    context.models.scene.hideCharacter(args.string(1), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaDeleteCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.deleteCharacter(args.string(1));
  }
}

class CharaEmoCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1);
    const duration = context.models.scene.emotionCharacter(tag, args.string(2));
    context.models.scene.render();
    if (context.isReplayTarget(command)) return;
    if (!context.replaying) await waitSeconds(duration, context.token);
    context.models.scene.clearEmotion(tag);
  }
}

class EmoDeleteCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.clearEmotion(args.string(1));
  }
}

class CharaFocusOnAllCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.scene.setAllCharacterFocus(true);
  }
}

class CharaFocusOnCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.focusCharacter(args.string(1), true);
  }
}

class CharaFocusOutCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.focusCharacter(args.string(1), false);
  }
}

class CharaFocusOutAllCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.scene.setAllCharacterFocus(false);
  }
}

class DefaultCharaColorCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.scene.setDefaultCharacterColor();
  }
}

class CharaMaskCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 1);
    context.models.scene.maskCharacter(args.string(1), args.float(2, 0), args.float(3, 0), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaItemCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    context.models.scene.itemCharacter(args.string(1), Number(args.string(2, '0')), args.float(3, 0), args.float(4, 0), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaReactionCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.scene.reactCharacter(args.string(1), args.string(2), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class CharaColorCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    context.models.scene.colorCharacter(args.string(1), seconds, args.string(3, '0'), args.string(4, '0'), args.string(5, '0'), args.string(6, '255'));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncCharaColorCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    const options = this.asyncOptions(args, 7, 8, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.colorCharacter(args.string(1), seconds, args.string(3, '0'), args.string(4, '0'), args.string(5, '0'), args.string(6, '255'));
    });
  }
}

class AsyncCharaPoseCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 3, 4, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.poseCharacter(args.string(1), Number.parseInt(args.string(2, '0'), 10) || 0);
    });
  }
}

class AsyncCharaDeleteCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    return this.runAsync(context, command, this.asyncOptions(args, 2, 3, 1, 0), async () => {
      context.models.scene.deleteCharacter(args.string(1));
    });
  }
}

class AsyncCharaFocusOnCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    return this.runAsync(context, command, this.asyncOptions(args, 2, 3, -1, 0), async () => {
      context.models.scene.focusCharacter(args.string(1), true);
    });
  }
}

class AsyncCharaFocusOnAllCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    return this.runAsync(context, command, this.asyncOptions(args, 2, 3, -1, 0), async () => {
      context.models.scene.setAllCharacterFocus(true);
    });
  }
}

class AsyncCharaFocusOutCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    return this.runAsync(context, command, this.asyncOptions(args, 3, 4, -1, 0), async () => {
      context.models.scene.focusCharacter(args.string(1), false);
    });
  }
}

class AsyncCharaFocusOutAllCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    return this.runAsync(context, command, this.asyncOptions(args, 2, 3, -1, 0), async () => {
      context.models.scene.setAllCharacterFocus(false);
    });
  }
}

class AsyncCharaMaskCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 1);
    return this.runAsync(context, command, this.asyncOptions(args, 5, 6, 1, seconds), async () => {
      context.models.scene.maskCharacter(args.string(1), args.float(2, 0), args.float(3, 0), seconds);
    });
  }
}

class AsyncCharaItemCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    return this.runAsync(context, command, this.asyncOptions(args, 6, 7, 1, seconds), async () => {
      context.models.scene.itemCharacter(args.string(1), Number(args.string(2, '0')), args.float(3, 0), args.float(4, 0), seconds);
    });
  }
}

class PriorityCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.setPriority(args.string(1), args.string(2), args.string(3, '0'), args.string(4, ''), args.string(5, ''));
  }
}

class StillLoadCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.loadStill(args.string(1), args.string(2));
  }
}

class StillChangeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.changeStill(args.string(1), args.int(2, 1));
  }
}

class AsyncStillChangeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 3, 4, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.changeStill(args.string(1), args.int(2, 1));
    });
  }
}

class StillShowCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    context.models.scene.fadeStill(args.string(1), true, seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncStillShowCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    const options = this.asyncOptions(args, 3, 4, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.fadeStill(args.string(1), true, seconds);
    });
  }
}

class StillHideCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    context.models.scene.fadeStill(args.string(1), false, seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncStillHideCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 0);
    const options = this.asyncOptions(args, 3, 4, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.fadeStill(args.string(1), false, seconds);
    });
  }
}

class StillDeleteCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.deleteStill(args.string(1));
  }
}

class AsyncStillDeleteCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 2, 3, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.deleteStill(args.string(1));
    });
  }
}

class SubimageCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.createSubImage(args.string(1), args.string(2), args.float(3, 0), args.string(4, ''), args.int(5, 0), args.string(6, ''), args.string(7, ''));
  }
}

class SubimageFadeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 0);
    context.models.scene.fadeSubImage(args.string(1), args.string(2, '255'), args.string(3, '255'), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncSubimageFadeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 0);
    const options = this.asyncOptions(args, 5, 6, 1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.fadeSubImage(args.string(1), args.string(2, '255'), args.string(3, '255'), seconds);
    });
  }
}

class SubimageDeleteCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.deleteSubImage(args.string(1));
  }
}

class AsyncSubimageDeleteCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 2, 3, 1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.deleteSubImage(args.string(1));
    });
  }
}

class BgCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.setBackground(args.string(1), args.on(2, true));
  }
}

class BgColorCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    context.models.scene.setBackgroundColor(args.string(1, '0'), args.string(2, '0'), args.string(3, '0'), args.string(4, '255'), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncBgColorCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    const options = this.asyncOptions(args, 6, 7, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.setBackgroundColor(args.string(1, '0'), args.string(2, '0'), args.string(3, '0'), args.string(4, '255'), seconds);
    });
  }
}

class CameraMoveCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 1);
    context.models.scene.moveCamera(args.string(1, 'Set'), args.string(2, 'X'), args.float(3, 1), seconds);
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncCameraMoveCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 1);
    const options = this.asyncOptions(args, 5, 6, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.moveCamera(args.string(1, 'Set'), args.string(2, 'X'), args.float(3, 1), seconds);
    });
  }
}

class CameraZoomCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 1);
    context.models.scene.zoomCamera(args.float(1, 1), seconds, args.string(3, 'Set'));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncCameraZoomCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(2, 1);
    const options = this.asyncOptions(args, 4, 5, -1, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.zoomCamera(args.float(1, 1), seconds, args.string(3, 'Set'));
    });
  }
}

class MoveCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.scene.moveTarget(args.string(1), args.string(2), seconds, args.float(4, 0), args.float(5, 0), args.string(6, 'Set'));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncMoveCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    const options = this.asyncOptions(args, 7, 8, 2, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.moveTarget(args.string(1), args.string(2), seconds, args.float(4, 0), args.float(5, 0), args.string(6, 'Set'));
    });
  }
}

class ScaleCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.scene.scaleTarget(args.string(1), args.string(2), seconds, args.float(4, 0), args.float(5, 0), args.string(6, 'Set'));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncScaleCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    const options = this.asyncOptions(args, 7, 8, 2, seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.scaleTarget(args.string(1), args.string(2), seconds, args.float(4, 0), args.float(5, 0), args.string(6, 'Set'));
    });
  }
}

class JumpCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 1);
    const count = args.int(5, 1);
    const loop = args.on(6, false);
    context.models.scene.jumpTarget(args.string(1), args.string(2), args.float(3, 0), seconds, count, loop);
    context.models.scene.render();
    if (!context.replaying && !loop) await waitSeconds(seconds * Math.max(1, count), context.token);
  }
}

class AsyncJumpCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(2);
    const seconds = args.float(4, 1);
    const count = args.int(5, 1);
    const loop = args.on(6, false);
    if (loop) context.models.async.stop(tag);
    return this.runAsync(
      context,
      command,
      this.asyncOptions(args, 8, 7, 2, loop ? 0 : seconds * Math.max(1, count)),
      async () => context.models.scene.jumpTarget(args.string(1), tag, args.float(3, 0), seconds, count, loop),
    );
  }
}

class JumpStopCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.stopJumpTarget(args.string(1), args.string(2));
  }
}

class ShakeCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    const count = args.int(6, 1);
    const loop = args.on(8, false);
    const shakeKind = args.int(9, 0);
    context.models.scene.shakeTarget(args.string(1), args.string(2), args.float(3, 0), args.float(4, 0), seconds, count, args.on(7, false), loop, shakeKind, args.on(10, false));
    if (!context.replaying && !loop) await waitSeconds(seconds, context.token);
  }
}

class AsyncShakeCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    const count = args.int(6, 1);
    const loop = args.on(8, false);
    const shakeKind = args.int(9, 0);
    const options = this.asyncOptions(args, 11, 12, 2, loop ? 0 : seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.shakeTarget(args.string(1), args.string(2), args.float(3, 0), args.float(4, 0), seconds, count, args.on(7, false), loop, shakeKind, args.on(10, false));
    });
  }
}

class ShakeAllCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    const count = args.int(4, 1);
    const loop = args.on(8, false);
    const shakeKind = args.int(7, 0);
    context.models.scene.shakeAll(args.float(1, 0), args.float(2, 0), args.float(3, 0), count, seconds, args.on(6, false), shakeKind, loop);
    if (!context.replaying && !loop) await waitSeconds(seconds, context.token);
  }
}

class AsyncShakeAllCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const seconds = args.float(5, 0);
    const count = args.int(4, 1);
    const loop = args.on(8, false);
    const shakeKind = args.int(7, 0);
    const options = this.asyncOptions(args, 9, 10, -1, loop ? 0 : seconds);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.shakeAll(args.float(1, 0), args.float(2, 0), args.float(3, 0), count, seconds, args.on(6, false), shakeKind, loop);
    });
  }
}

class ShakeAllStopCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.scene.stopShakeAll();
  }
}

class PrefabLoadCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.loadPrefab(args.string(1), args.string(2), args.string(3), args.int(4, 0), args.string(5, ''), args.string(6, ''));
  }
}

class PrefabShowCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(3, 1);
    context.models.scene.showPrefab(args.string(1), args.on(2, true), seconds, args.float(4, 0), args.float(5, 0), args.string(6, ''));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncPrefabShowCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 2, 3, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showPrefab(args.string(1), true, 0, args.float(4, 0), args.float(5, 0), args.string(6, ''));
    });
  }
}

class PrefabHideAllCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.showPrefabAll(args.string(1), '', false, 0, 0, '');
  }
}

class AsyncPrefabHideAllCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 2, 3, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showPrefabAll(args.string(1), '', false, 0, 0, '');
    });
  }
}

class PrefabLoadUiCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.loadPrefabUi(args.string(1), args.string(2), args.string(3), args.int(4, 0), args.string(5, ''), args.string(6, ''));
  }
}

class PrefabShowUiCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.showPrefabUi(args.string(1), args.on(2, true), 0);
  }
}

class AsyncPrefabShowUiCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 4, 5, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showPrefabUi(args.string(1), args.on(2, true), 0);
    });
  }
}

class PrefabShowAllCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const seconds = args.float(4, 0);
    context.models.scene.showPrefabAll(args.string(1), args.string(2), args.on(3, true), seconds, args.float(5, 0), args.string(6, ''));
    if (!context.replaying) await waitSeconds(seconds, context.token);
  }
}

class AsyncPrefabShowAllCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 4, 5, 1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showPrefabAll(args.string(1), args.string(2), args.on(3, true), 0, args.float(6, 0), args.string(7, ''));
    });
  }
}

class PrefabDeleteUiCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.deletePrefabUi(args.string(1));
  }
}

class PrefabDeleteCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.deletePrefab(args.string(1));
  }
}

class PrefabDeleteAllCommand extends NovelCommandBase {
  async onExecute(context) {
    context.models.scene.deletePrefabAll();
  }
}

class ItemCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    context.models.scene.showItem(args.on(1, true), args.string(2));
  }
}

class SePlayIngameCommand extends NovelCommandBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'se');
    const cue = args.string(3, args.string(2, ''));
    const fadeInSeconds = args.float(4, .75);
    const volume = args.float(5, 1);
    if (context.replaying) return;

    if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
      window._liveChannels[tag].origVolume = volume;
      const seFactor = window.app?.config?.seVolume ?? 1.0;
      const targetVolume = volume * seFactor;
      try {
        const soundModel = context.models.sound;
        if (typeof soundModel.fadeChannel === 'function') {
          soundModel.fadeChannel('se', tag, targetVolume, 0);
        } else if (typeof soundModel.fade === 'function') {
          soundModel.fade(tag, targetVolume, 0);
        }
        const ch = soundModel.channels?.[tag] || soundModel[tag];
        if (ch) ch.volume = targetVolume;
      } catch(e) {}
      return;
    }

    const seFactor = window.app?.config?.seVolume ?? 1.0;
    context.models.sound.play(cue, 'se', tag, { volume: volume * seFactor, fadeInSeconds });

    window._liveChannels = window._liveChannels || {};
    window._liveChannels[tag] = {
      type: 'se',
      currentCue: cue,
      origVolume: volume,
      soundModel: context.models.sound
    };
  }
}

class AsyncSePlayIngameCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1, 'se');
    const cue = args.string(3, args.string(2, ''));
    const fadeInSeconds = args.float(4, .75);
    const volume = args.float(5, 1);
    const options = this.asyncOptions(args, 6, 7, 1, 0);
    return this.runAsync(context, command, options, async () => {
      if (context.replaying) return;

      if (window._liveChannels && window._liveChannels[tag] && window._liveChannels[tag].currentCue === cue) {
        window._liveChannels[tag].origVolume = volume;
        const seFactor = window.app?.config?.seVolume ?? 1.0;
        const targetVolume = volume * seFactor;
        try {
          const soundModel = context.models.sound;
          if (typeof soundModel.fadeChannel === 'function') {
            soundModel.fadeChannel('se', tag, targetVolume, 0);
          } else if (typeof soundModel.fade === 'function') {
            soundModel.fade(tag, targetVolume, 0);
          }
          const ch = soundModel.channels?.[tag] || soundModel[tag];
          if (ch) ch.volume = targetVolume;
        } catch(e) {}
        return;
      }

      const seFactor = window.app?.config?.seVolume ?? 1.0;
      context.models.sound.play(cue, 'se', tag, { volume: volume * seFactor, fadeInSeconds });

      window._liveChannels = window._liveChannels || {};
      window._liveChannels[tag] = {
        type: 'se',
        currentCue: cue,
        origVolume: volume,
        soundModel: context.models.sound
      };
    });
  }
}

class AsyncCharaMoveCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const moveType = args.string(2, 'Set');
    const duration = normalizeCharaMoveType(moveType) === 'set' ? 0 : args.float(5, 1);
    const options = this.asyncOptions(args, 6, 7, 1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.moveCharacter(args.string(1), moveType, args.string(3), args.float(4, 0), duration);
    });
  }
}

class AsyncCharaScaleCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const duration = args.float(3, 0);
    const options = this.asyncOptions(args, 4, 5, 1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.scaleCharacter(args.string(1), args.float(2, 1), duration);
    });
  }
}

class AsyncCharaShowCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const duration = args.float(2, .25);
    const options = this.asyncOptions(args, 3, 4, -1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showCharacter(args.string(1), duration, 1);
    });
  }
}

class AsyncCharaShowAlphaCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const duration = args.float(3, .25);
    const options = this.asyncOptions(args, 4, 5, -1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.showCharacter(args.string(1), duration, args.float(2, 1));
    });
  }
}

class AsyncCharaHideCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const duration = args.float(2, .25);
    const options = this.asyncOptions(args, 3, 4, -1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.hideCharacter(args.string(1), duration);
    });
  }
}

class AsyncCharaFaceCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const options = this.asyncOptions(args, 3, 4, -1, 0);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.faceCharacter(args.string(1), args.string(2));
    });
  }
}

class AsyncCharaEmoCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const tag = args.string(1);
    const options = this.asyncOptions(args, 3, 4, -1, 0);
    return this.runAsync(context, command, options, async () => {
      const duration = context.models.scene.emotionCharacter(tag, args.string(2));
      context.models.scene.render();
      if (context.isReplayTarget(command)) return;
      if (context.replaying) {
        context.models.scene.clearEmotion(tag);
        return;
      }
      await waitAsyncSeconds(duration, context.asyncToken);
      context.models.scene.clearEmotion(tag);
    });
  }
}

class AsyncCharaReactionCommand extends NovelCommandAsyncBase {
  async onExecute(context, command, args) {
    const duration = args.float(3, 1);
    const options = this.asyncOptions(args, 4, 5, -1, duration);
    return this.runAsync(context, command, options, async () => {
      context.models.scene.reactCharacter(args.string(1), args.string(2), duration);
    });
  }
}

function buildCommandRegistry() {
  return new NovelCommandRegistry()
    .register(':label', new LabelCommand())
    .register('labeljump', new LabelJumpCommand())
    .register('plot', new PlotCommand())
    .register('endof', new EndOfCommand())
    .register('wait', new WaitCommand())
    .register('waitorclick', new WaitOrClickCommand())
    .register('asyncwait', new AsyncWaitCommand())
    .register('asyncskipwait', new AsyncSkipWaitCommand())
    .register('asyncstopwait', new AsyncStopWaitCommand())
    .register('cleanall', new CleanAllCommand())
    .register('cleanskip', new CleanSkipCommand())
    .register('initend', new NoopCommand())
    .register('message', new MessageCommand())
    .register('l2dmessage', new L2DMessageCommand())
    .register('messagetextcenter', new MessageTextCenterCommand())
    .register('messagetextunder', new MessageTextUnderCommand())
    .register('title', new TitleCommand())
    .register('window', new WindowCommand())
    .register('messagetextwindow', new MessageTextWindowCommand())
    .register('uivisible', new UiVisibleCommand())
    .register('adultui', new AdultUiCommand())
    .register('linework', new LineworkCommand())
    .register('fade', new FadeCommand())
    .register('asyncfade', new AsyncFadeCommand())
    .register('crossfadeready', new CrossFadeReadyCommand())
    .register('asynccrossfadeready', new AsyncCrossFadeReadyCommand())
    .register('crossfade', new CrossFadeCommand())
    .register('asynccrossfade', new AsyncCrossFadeCommand())
    .register('colorfade', new ColorFadeCommand())
    .register('asynccolorfade', new AsyncColorFadeCommand())
    .register('transitioncrossfadeready', new TransitionCrossFadeReadyCommand())
    .register('asynctransitioncrossfadeready', new AsyncTransitionCrossFadeReadyCommand())
    .register('transitioncrossfade', new TransitionCrossFadeCommand())
    .register('asynctransitioncrossfade', new AsyncTransitionCrossFadeCommand())
    .register('transitionfade', new TransitionFadeCommand())
    .register('asynctransitionfade', new AsyncTransitionFadeCommand())
    .register('blur', new BlurCommand())
    .register('asyncblur', new AsyncBlurCommand())
    .register('screeneffect', new ScreenEffectCommand())
    .register('asyncscreeneffect', new AsyncScreenEffectCommand())
    .register('live2dinit', new Live2DInitCommand())
    .register('l2dshow', new L2DShowCommand())
    .register('l2dhide', new L2DHideCommand())
    .register('l2dlipsyncmode', new L2DLipSyncModeCommand())
    .register('l2dmotion', new L2DMotionCommand())
    .register('asyncl2dmotion', new AsyncL2DMotionCommand())
    .register('asyncl2dhide', new AsyncL2DHideCommand())
    .register('bgmplay', new BgmPlayCommand())
    .register('asyncbgmplay', new AsyncBgmPlayCommand())
    .register('bgmplayworkunit', new BgmPlayWorkunitCommand())
    .register('asyncbgmplayworkunit', new AsyncBgmPlayWorkunitCommand())
    .register('bgmfade', new BgmFadeCommand())
    .register('asyncbgmfade', new AsyncBgmFadeCommand())
    .register('bgmstop', new BgmStopCommand())
    .register('asyncbgmstop', new AsyncBgmStopCommand())
    .register('bgvplay', new BgvPlayCommand())
    .register('bgvfade', new BgvFadeCommand())
    .register('bgvstop', new BgvStopCommand())
    .register('loadvoice', new LoadVoiceCommand())
    .register('voice', new VoiceCommand())
    .register('voicestop', new VoiceStopCommand())
    .register('seplay', new SePlayCommand())
    .register('asyncseplay', new AsyncSePlayCommand())
    .register('sefade', new SeFadeCommand())
    .register('asyncsefade', new AsyncSeFadeCommand())
    .register('seplayingame', new SePlayIngameCommand())
    .register('asyncseplayingame', new AsyncSePlayIngameCommand())
    .register('sestop', new SeStopCommand())
    .register('asyncsestop', new AsyncSeStopCommand())
    .register('charaload', new CharaloadCommand())
    .register('charadelete', new CharaDeleteCommand())
    .register('charaemo', new CharaEmoCommand())
    .register('charaface', new CharaFaceCommand())
    .register('charafocuson', new CharaFocusOnCommand())
    .register('charafocusout', new CharaFocusOutCommand())
    .register('charafocusoutall', new CharaFocusOutAllCommand())
    .register('charapose', new CharaPoseCommand())
    .register('charamove', new CharaMoveCommand())
    .register('charamask', new CharaMaskCommand())
    .register('charaitem', new CharaItemCommand())
    .register('charareaction', new CharaReactionCommand())
    .register('charascale', new CharaScaleCommand())
    .register('characolor', new CharaColorCommand())
    .register('charashow', new CharaShowCommand())
    .register('charahide', new CharaHideCommand())
    .register('charashowalpha', new CharaShowAlphaCommand())
    .register('charafocusonall', new CharaFocusOnAllCommand())
    .register('defaultcharacolor', new DefaultCharaColorCommand())
    .register('emodelete', new EmoDeleteCommand())
    .register('bg', new BgCommand())
    .register('bgcolor', new BgColorCommand())
    .register('asyncbgcolor', new AsyncBgColorCommand())
    .register('cameramove', new CameraMoveCommand())
    .register('asynccameramove', new AsyncCameraMoveCommand())
    .register('camerazoom', new CameraZoomCommand())
    .register('asynccamerazoom', new AsyncCameraZoomCommand())
    .register('move', new MoveCommand())
    .register('asyncmove', new AsyncMoveCommand())
    .register('scale', new ScaleCommand())
    .register('asyncscale', new AsyncScaleCommand())
    .register('priority', new PriorityCommand())
    .register('stillload', new StillLoadCommand())
    .register('stillchange', new StillChangeCommand())
    .register('asyncstillchange', new AsyncStillChangeCommand())
    .register('stillshow', new StillShowCommand())
    .register('asyncstillshow', new AsyncStillShowCommand())
    .register('stillhide', new StillHideCommand())
    .register('asyncstillhide', new AsyncStillHideCommand())
    .register('stilldelete', new StillDeleteCommand())
    .register('asyncstilldelete', new AsyncStillDeleteCommand())
    .register('subimage', new SubimageCommand())
    .register('subimagefade', new SubimageFadeCommand())
    .register('asyncsubimagefade', new AsyncSubimageFadeCommand())
    .register('subimagedelete', new SubimageDeleteCommand())
    .register('asyncsubimagedelete', new AsyncSubimageDeleteCommand())
    .register('prefabload', new PrefabLoadCommand())
    .register('prefabshow', new PrefabShowCommand())
    .register('asyncprefabshow', new AsyncPrefabShowCommand())
    .register('prefabhideall', new PrefabHideAllCommand())
    .register('asyncprefabhideall', new AsyncPrefabHideAllCommand())
    .register('prefabloadui', new PrefabLoadUiCommand())
    .register('prefabuiload', new PrefabLoadUiCommand())
    .register('prefabshowui', new PrefabShowUiCommand())
    .register('asyncprefabshowui', new AsyncPrefabShowUiCommand())
    .register('prefabshowall', new PrefabShowAllCommand())
    .register('asyncprefabshowall', new AsyncPrefabShowAllCommand())
    .register('prefabdelete', new PrefabDeleteCommand())
    .register('prefabdeleteall', new PrefabDeleteAllCommand())
    .register('prefabdeleteui', new PrefabDeleteUiCommand())
    .register('item', new ItemCommand())
    .register('jump', new JumpCommand())
    .register('jumpstop', new JumpStopCommand())
    .register('shake', new ShakeCommand())
    .register('shakeall', new ShakeAllCommand())
    .register('asyncshakeall', new AsyncShakeAllCommand())
    .register('shakeallstop', new ShakeAllStopCommand())
    .register('asyncjump', new AsyncJumpCommand())
    .register('asyncshake', new AsyncShakeCommand())
    .register('asynccharamove', new AsyncCharaMoveCommand())
    .register('asynccharascale', new AsyncCharaScaleCommand())
    .register('asynccharacolor', new AsyncCharaColorCommand())
    .register('asynccharapose', new AsyncCharaPoseCommand())
    .register('asynccharadelete', new AsyncCharaDeleteCommand())
    .register('asynccharafocuson', new AsyncCharaFocusOnCommand())
    .register('asynccharafocusonall', new AsyncCharaFocusOnAllCommand())
    .register('asynccharafocusout', new AsyncCharaFocusOutCommand())
    .register('asynccharafocusoutall', new AsyncCharaFocusOutAllCommand())
    .register('asynccharamask', new AsyncCharaMaskCommand())
    .register('asynccharaitem', new AsyncCharaItemCommand())
    .register('asynccharashow', new AsyncCharaShowCommand())
    .register('asynccharashowalpha', new AsyncCharaShowAlphaCommand())
    .register('asynccharahide', new AsyncCharaHideCommand())
    .register('asynccharaface', new AsyncCharaFaceCommand())
    .register('asynccharaemo', new AsyncCharaEmoCommand())
    .register('asynccharareaction', new AsyncCharaReactionCommand());
}

function isTextPauseCommand(commandName) {
  return new Set(['message', 'l2dmessage', 'messagetextcenter', 'messagetextunder', 'title']).has(String(commandName || '').toLowerCase());
}

async function fetchJson(url) {
  const res = await fetch(url, { cache: 'no-store' });
  if (!res.ok) throw new Error(`${res.status} ${url}`);
  return res.json();
}

async function fetchJsonOptional(url, fallback) {
  try {
    return await fetchJson(url);
  } catch (_) {
    return fallback;
  }
}

function baseCommandName(commandName) {
  const name = String(commandName || '').toLowerCase();
  return name.startsWith('async') ? name.slice(5) : name;
}

function parseAsyncMode(value) {
  return String(value || '').trim().toUpperCase() === 'STOP' ? 'STOP' : 'CONT';
}

function parseOnOff(value, fallback = false) {
  const text = String(value ?? '').trim().toLowerCase();
  if (['on', 'true', '1'].includes(text)) return true;
  if (['off', 'false', '0'].includes(text)) return false;
  return fallback;
}

function normalizeTargetType(value) {
  const key = normalizeAssetKey(value);
  if (['back', 'bg', 'background'].includes(key)) return 'back';
  if (['chara', 'character'].includes(key)) return 'chara';
  if (['subimage', 'still'].includes(key)) return 'subimage';
  if (['prefab', 'prefabui', 'ui', 'other'].includes(key)) return 'prefabui';
  return key || 'object';
}

function byteToUnit(value) {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) return 0;
  if (numeric > 1) return clamp(numeric / 255, 0, 1);
  return clamp(numeric, 0, 1);
}

function normalizeAlpha(value) {
  return byteToUnit(value);
}

function rgbaByte(r, g, b, alpha = 255) {
  const rr = clamp(Math.round(Number(r) || 0), 0, 255);
  const gg = clamp(Math.round(Number(g) || 0), 0, 255);
  const bb = clamp(Math.round(Number(b) || 0), 0, 255);
  return `rgba(${rr},${gg},${bb},${byteToUnit(alpha)})`;
}

function rgbaFloat(r, g, b, alpha = 1) {
  const rr = clamp(Number(r) || 0, 0, 1) * 255;
  const gg = clamp(Number(g) || 0, 0, 1) * 255;
  const bb = clamp(Number(b) || 0, 0, 1) * 255;
  return `rgba(${rr},${gg},${bb},${clamp(Number(alpha) || 0, 0, 1)})`;
}

function easingToCss(value) {
  const key = normalizeAssetKey(value || 'linear');
  if (key.includes('easeinout')) return 'ease-in-out';
  if (key.includes('easein')) return 'ease-in';
  if (key.includes('easeout')) return 'ease-out';
  return 'linear';
}

function screenEffectFilter(effect, value) {
  const key = normalizeAssetKey(effect);
  const amount = Number.isFinite(Number(value)) ? Number(value) : 1;
  if (key === 'bloom') return `brightness(${1 + Math.max(0, amount) * 0.08}) saturate(${1 + Math.max(0, amount) * 0.12})`;
  if (key.includes('blur')) return `blur(${Math.max(0, amount) * 4}px)`;
  if (key.includes('gray') || key.includes('mono')) return 'grayscale(1)';
  if (key.includes('sepia')) return 'sepia(1)';
  if (key.includes('invert')) return 'invert(1)';
  return `brightness(${1 + Math.max(0, amount) * 0.04})`;
}

function characterFilter(item) {
  const parts = [];
  if (item.focus === false) parts.push('brightness(.62) saturate(.82)');
  if (item.color) {
    const a = normalizeAlpha(item.color.alpha);
    const brightness = (0.2126 * byteToUnit(item.color.r)) + (0.7152 * byteToUnit(item.color.g)) + (0.0722 * byteToUnit(item.color.b));
    parts.push(`brightness(${clamp(brightness * 1.8, 0.05, 2)}) opacity(${a})`);
  }
  return parts.join(' ');
}

function mergeTransition(current, nextTransformTransition) {
  const kept = String(current || '')
    .split(',')
    .map((part) => part.trim())
    .filter((part) => part && !part.startsWith('transform '));
  kept.push(nextTransformTransition);
  return kept.join(', ');
}

function resolveSceneAssetImage(asset) {
  return resolveSceneAssetInfo(asset).src;
}

function resolveSceneAssetInfo(asset) {
  const text = String(asset || '');
  const leaf = assetLeaf(text);
  const bgKey = normalizeAssetKey(leaf);
  const isNovelBgPath = /ui\/bg\/novel/i.test(text);
  if (/^abg\d+[a-z]?$/i.test(leaf) || isNovelBgPath) {
    const meta = app.backgroundAssets.get(bgKey);
    const width = Number(meta?.width) || 0;
    const height = Number(meta?.height) || 0;
    return {
      src: `${BG_DATA_ROOT}${bgKey}.png`,
      width,
      height,
      fullFrame: isNovelBgPath || /^abg\d+[a-z]?$/i.test(leaf) || (width >= 512 && height >= 512),
    };
  }
  return { src: '', width: 0, height: 0, fullFrame: false };
}

function assetLeaf(asset) {
  return String(asset || '').split(/[\\/]/).filter(Boolean).pop() || '';
}

function normalizeAssetKey(value) {
  return String(value || '').trim().toLowerCase().replace(/[^a-z0-9]+/g, '');
}

function normalizeAudioCueKey(value) {
  return String(value || '').trim().toLowerCase().replace(/[^a-z0-9_.-]+/g, '_').replace(/^_+|_+$/g, '');
}

function isThoughtMessage(value) {
  const text = String(value || '').replace(/<br\s*\/?>/gi, '').trim();
  if (!text) return false;
  return (text.startsWith('（') && text.includes('）')) || (text.startsWith('(') && text.includes(')'));
}

function screenBlurTargetLayers(target) {
  if (target === 'back' || target === 'bg' || target === 'background') return [el.bgLayer];
  if (target === 'chara' || target === 'character') return [el.sceneLayer];
  if (target === 'l2d' || target === 'live2d') return [el.live2dCanvas, el.fallbackTexture];
  return [el.bgLayer, el.live2dCanvas, el.fallbackTexture, el.sceneLayer];
}

function normalizeCharaFace(value) {
  const key = normalizeAssetKey(value);
  if (!key) return 'normal';
  if (key === 'eyeclose') return 'closed';
  if (key === 'eyeopen') return 'eyeopen';
  if (key.startsWith('face')) return key.slice(4) || 'normal';
  return key;
}

function currentCharaFaceKey(item) {
  if (item.eyeClosed && item.asset?.faces?.closed) return 'closed';
  return item.baseFace || 'normal';
}

function resolveCharaMoveParameter(parameter, value, character) {
  const key = normalizeAssetKey(parameter);
  const numeric = Number(value);
  const finalValue = Number.isFinite(numeric) ? numeric : 0;
  if (key === 'x') return { axis: 'x', value: finalValue };
  if (key === 'y') return { axis: 'y', value: finalValue };
  if (key === 'leftd') return { axis: 'x', value: finalValue - 200 };
  if (key === 'rightd') return { axis: 'x', value: finalValue + 200 };
  if (key === 'leftt') return { axis: 'x', value: finalValue - 300 };
  if (key === 'rightt') return { axis: 'x', value: finalValue + 300 };
  if (key === 'charaheight') return { axis: 'y', value: characterDefaultHeight(character) + finalValue };
  return { axis: 'x', value: finalValue };
}

function normalizeCharaMoveType(value) {
  return normalizeAssetKey(value || 'set');
}

function resolveCharaMoveValue(moveType, value, current) {
  const type = normalizeCharaMoveType(moveType);
  const original = Number(current);
  const base = Number.isFinite(original) ? original : 0;
  const amount = Number.isFinite(Number(value)) ? Number(value) : 0;
  if (type === 'set' || type === 'lineartarget' || type === 'easeintarget' || type === 'easeouttarget') {
    return { value: amount, instant: type === 'set' };
  }
  if (type === 'add' || type === 'linear' || type === 'easein' || type === 'easeout') {
    return { value: base + amount, instant: type === 'add' };
  }
  return { value: base, instant: true };
}

function charaMoveEasing(value) {
  const type = normalizeCharaMoveType(value);
  if (type === 'easein' || type === 'easeintarget') return 'ease-in';
  if (type === 'easeout') return 'ease-out';
  if (type === 'easeouttarget') return 'ease-out';
  return 'linear';
}

function characterDefaultHeight(character) {
  const value = Number(character?.asset?.defaultHeight ?? character?.defaultHeight);
  return Number.isFinite(value) ? value : 0;
}

function rectSize(rect, fallbackX, fallbackY) {
  const size = rect?.sizeDelta || {};
  const x = Number(size.x);
  const y = Number(size.y);
  return {
    x: Number.isFinite(x) && Math.abs(x) > 0.0001 ? Math.abs(x) : fallbackX,
    y: Number.isFinite(y) && Math.abs(y) > 0.0001 ? Math.abs(y) : fallbackY,
  };
}

function rectPosition(rect) {
  const position = rect?.anchoredPosition || {};
  return {
    x: Number(position.x) || 0,
    y: Number(position.y) || 0,
  };
}

function rectWorldPosition(rect) {
  const position = rect?.worldPosition || rect?.anchoredPosition || {};
  return {
    x: Number(position.x) || 0,
    y: Number(position.y) || 0,
  };
}

function rectScale(rect, fallback) {
  const scale = rect?.localScale || {};
  return {
    x: Number(scale.x) || fallback,
    y: Number(scale.y) || fallback,
  };
}

function rectPivot(rect) {
  const pivot = rect?.pivot || {};
  const x = Number(pivot.x);
  const y = Number(pivot.y);
  return {
    x: Number.isFinite(x) ? x : 0.5,
    y: Number.isFinite(y) ? y : 0.5,
  };
}

function emotionAttachmentTransform(asset) {
  const emotionRect = asset?.emotionRect || {};
  const zoomRect = asset?.zoomRect || {};
  return {
    position: rectPosition(emotionRect),
    scale: rectScale(zoomRect, 1),
    pivot: rectPivot(emotionRect),
  };
}

function cssEscape(value) {
  if (window.CSS?.escape) return CSS.escape(value);
  return String(value).replace(/["\\]/g, '\\$&');
}

function isImmediateDelay(value) {
  const seconds = Math.max(0, Number(value) || 0);
  return seconds <= 0.000001;
}

function evaluateMotionCurve(segments, time) {
  if (!Array.isArray(segments) || segments.length < 2) return null;
  let previousTime = Number(segments[0]) || 0;
  let previousValue = Number(segments[1]) || 0;
  if (time <= previousTime) return previousValue;

  let i = 2;
  while (i < segments.length) {
    const type = Number(segments[i++]) || 0;
    if (type === 0 || type === 2 || type === 3) {
      const nextTime = Number(segments[i++]);
      const nextValue = Number(segments[i++]);
      if (!Number.isFinite(nextTime) || !Number.isFinite(nextValue)) break;
      if (time <= nextTime) {
        if (type === 2) return previousValue;
        if (type === 3) return nextValue;
        const span = Math.max(0.000001, nextTime - previousTime);
        const t = clamp((time - previousTime) / span, 0, 1);
        return previousValue + (nextValue - previousValue) * t;
      }
      previousTime = nextTime;
      previousValue = nextValue;
      continue;
    }

    if (type === 1) {
      const cp1Time = Number(segments[i++]);
      const cp1Value = Number(segments[i++]);
      const cp2Time = Number(segments[i++]);
      const cp2Value = Number(segments[i++]);
      const endTime = Number(segments[i++]);
      const endValue = Number(segments[i++]);
      if (!Number.isFinite(endTime) || !Number.isFinite(endValue)) break;
      if (time <= endTime) {
        return cubicBezierValueAtTime(
          previousTime,
          previousValue,
          cp1Time,
          cp1Value,
          cp2Time,
          cp2Value,
          endTime,
          endValue,
          time,
        );
      }
      previousTime = endTime;
      previousValue = endValue;
      continue;
    }

    break;
  }
  return previousValue;
}

function cubicBezierValueAtTime(startTime, startValue, cp1Time, cp1Value, cp2Time, cp2Value, endTime, endValue, time) {
  const span = Math.max(0.000001, endTime - startTime);
  const target = clamp((time - startTime) / span, 0, 1);
  const x1 = clamp((cp1Time - startTime) / span, 0, 1);
  const x2 = clamp((cp2Time - startTime) / span, 0, 1);
  let lo = 0;
  let hi = 1;
  let t = target;
  for (let i = 0; i < 12; i += 1) {
    const x = cubicBezierValue(0, x1, x2, 1, t);
    if (x < target) lo = t;
    else hi = t;
    t = (lo + hi) * 0.5;
  }
  return cubicBezierValue(startValue, cp1Value, cp2Value, endValue, t);
}

function cubicBezierValue(p0, p1, p2, p3, t) {
  const u = 1 - t;
  return (u * u * u * p0) + (3 * u * u * t * p1) + (3 * u * t * t * p2) + (t * t * t * p3);
}

function isAllTag(tag) {
  const key = normalizeKey(tag);
  return key === 'all' || key === '*';
}

function waitSeconds(seconds, token) {
  return waitSecondsWhile(seconds, () => token === app.runToken);
}

function waitAsyncSeconds(seconds, token) {
  return waitSecondsWhile(seconds, () => token === app.asyncToken);
}

function waitFrame() {
  return new Promise((resolve) => requestAnimationFrame(resolve));
}

function waitSecondsWhile(seconds, isActive) {
  const ms = Math.max(0, Number(seconds) || 0) * 1000;
  if (!ms || !isActive() || app.fastForward) return Promise.resolve();
  return new Promise((resolve) => {
    let frame;
    const id = setTimeout(()=>{cancelAnimationFrame(frame);resolve()}, ms);
    const check = () => {
      if (!isActive() || app.fastForward) {
        clearTimeout(id);
        resolve();
      } else {
        frame=requestAnimationFrame(check);
      }
    };
    frame=requestAnimationFrame(check);
  });
}

function fadeAudio(audio, targetVolume, seconds, done) {
  const fadeId=audio.fadeId=(audio.fadeId||0)+1;
  const start = audio.volume;
  const end = clamp(targetVolume, 0, 1);
  const duration = Math.max(0, seconds) * 1000;
  if (!duration) {
    audio.volume = end;
    done?.();
    return;
  }
  const started = performance.now();
  const tick = () => {
    if(audio.fadeId!==fadeId)return;
    const t = clamp((performance.now() - started) / duration, 0, 1);
    audio.volume = start + (end - start) * t;
    if (t < 1) requestAnimationFrame(tick);
    else done?.();
  };
  requestAnimationFrame(tick);
}

function setStatus(text, error = false) {
  el.statusLine.textContent = text || '';
  el.statusLine.style.color = error ? 'var(--danger)' : 'var(--muted)';
}

function pulseFallback() {
  el.fallbackTexture.animate([
    { transform: 'scale(1)' },
    { transform: 'scale(1.018)' },
    { transform: 'scale(1)' },
  ], { duration: 320, easing: 'ease-out' });
}

function resizeOverlayCanvas(canvas) {
  const dpr = window.devicePixelRatio || 1;
  const width = Math.max(1, Math.round((el.stage.clientWidth || 1) * dpr));
  const height = Math.max(1, Math.round((el.stage.clientHeight || 1) * dpr));
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width;
    canvas.height = height;
  }
  return dpr;
}

function pixelateCanvasMesh(source, target, scratch, mesh, blockSize) {
  const rect = mesh.rect || {};
  const x = clamp(rect.x, 0, target.width);
  const y = clamp(rect.y, 0, target.height);
  const width = clamp(rect.width, 0, target.width - x);
  const height = clamp(rect.height, 0, target.height - y);
  if (width <= 1 || height <= 1) return;

  const smallWidth = Math.max(1, Math.ceil(width / Math.max(1, blockSize)));
  const smallHeight = Math.max(1, Math.ceil(height / Math.max(1, blockSize)));
  scratch.width = smallWidth;
  scratch.height = smallHeight;
  const scratchCtx = scratch.getContext('2d', { willReadFrequently: true });
  const targetCtx = target.getContext('2d', { willReadFrequently: true });
  if (!scratchCtx || !targetCtx) return;

  scratchCtx.imageSmoothingEnabled = true;
  scratchCtx.clearRect(0, 0, smallWidth, smallHeight);
  scratchCtx.drawImage(source, x, y, width, height, 0, 0, smallWidth, smallHeight);

  targetCtx.save();
  buildMeshClipPath(targetCtx, mesh.points, mesh.indices);
  targetCtx.clip();
  targetCtx.imageSmoothingEnabled = false;
  targetCtx.drawImage(scratch, 0, 0, smallWidth, smallHeight, x, y, width, height);
  targetCtx.imageSmoothingEnabled = true;
  targetCtx.restore();
}

function buildMeshClipPath(ctx, points, indices) {
  ctx.beginPath();
  for (let i = 0; i + 2 < indices.length; i += 3) {
    const a = points[indices[i]];
    const b = points[indices[i + 1]];
    const c = points[indices[i + 2]];
    if (!a || !b || !c) continue;
    ctx.moveTo(a.x, a.y);
    ctx.lineTo(b.x, b.y);
    ctx.lineTo(c.x, c.y);
    ctx.closePath();
  }
}

function buildTransitionSnapshot() {
  const snapshot = document.createElement('div');
  snapshot.className = 'transition-snapshot';
  snapshot.appendChild(cloneTransitionLayer(el.bgLayer, 'transition-bg-copy'));

  const canvasCopy = captureCanvasImage(el.live2dCanvas);
  if (canvasCopy) snapshot.appendChild(canvasCopy);
  const mosaicCopy = captureCanvasImage(el.mosaicLayer);
  if (mosaicCopy) snapshot.appendChild(mosaicCopy);
  snapshot.appendChild(cloneTransitionLayer(el.fallbackTexture, 'transition-fallback-copy'));
  snapshot.appendChild(cloneTransitionLayer(el.sceneLayer, 'transition-scene-copy'));
  snapshot.appendChild(cloneTransitionLayer(el.screenEffectLayer, 'transition-screen-effect-copy'));
  return snapshot;
}

function cloneTransitionLayer(source, extraClass) {
  const clone = source.cloneNode(true);
  stripIds(clone);
  clone.classList.add('transition-layer-copy');
  if (extraClass) clone.classList.add(extraClass);
  clone.style.position = 'absolute';
  clone.style.inset = '0';
  clone.style.pointerEvents = 'none';

  const computed = getComputedStyle(source);
  clone.style.opacity = computed.opacity;
  clone.style.filter = computed.filter === 'none' ? '' : computed.filter;
  clone.style.display = computed.display;
  if (source === el.bgLayer) {
    clone.style.backgroundImage = computed.backgroundImage;
    clone.style.backgroundPosition = computed.backgroundPosition;
    clone.style.backgroundRepeat = computed.backgroundRepeat;
    clone.style.backgroundSize = computed.backgroundSize;
  }
  if (source === el.fallbackTexture) {
    clone.style.width = computed.width;
    clone.style.height = computed.height;
    clone.style.maxWidth = computed.maxWidth;
    clone.style.objectFit = computed.objectFit;
    clone.style.margin = computed.margin;
  }
  return clone;
}

function captureCanvasImage(canvas) {
  if (!canvas || !canvas.width || !canvas.height) return null;
  try {
    const source = canvas.toDataURL('image/png');
    if (!source || source.length < 128) return null;
    const image = document.createElement('img');
    image.className = 'transition-canvas-copy';
    image.src = source;
    const computed = getComputedStyle(canvas);
    image.style.clipPath = computed.clipPath === 'none' ? '' : computed.clipPath;
    image.style.webkitClipPath = computed.webkitClipPath === 'none' ? '' : computed.webkitClipPath;
    image.style.transform = computed.transform === 'none' ? '' : computed.transform;
    image.style.transformOrigin = computed.transformOrigin;
    image.style.filter = computed.filter === 'none' ? '' : computed.filter;
    image.style.opacity = computed.opacity;
    return image;
  } catch (_) {
    return null;
  }
}

function stripIds(node) {
  if (node.removeAttribute) node.removeAttribute('id');
  for (const child of Array.from(node.children || [])) stripIds(child);
}

function createEmotionPart(part, index) {
  const image = document.createElement('img');
  image.className = 'scene-character-emotion-part';
  image.alt = '';
  image.dataset.partIndex = String(index);
  image.dataset.src = `${CHARA_EMOTION_ROOT}${part.file}`;
  image.src = image.dataset.src;
  return image;
}

function applyEmotionPartLayout(image, part, unitScale) {
  const position = part?.position || {};
  const size = part?.size || {};
  const pivot = part?.pivot || {};
  const scale = part?.localScale || {};
  const x = Number(position.x) || 0;
  const y = Number(position.y) || 0;
  const width = Math.max(1, Number(size.x) || Number(part?.naturalWidth) || 150);
  const height = Math.max(1, Number(size.y) || Number(part?.naturalHeight) || 150);
  const pivotX = Number.isFinite(Number(pivot.x)) ? Number(pivot.x) : 0.5;
  const pivotY = Number.isFinite(Number(pivot.y)) ? Number(pivot.y) : 0.5;
  const scaleX = Number.isFinite(Number(scale.x)) ? Number(scale.x) : 1;
  const scaleY = Number.isFinite(Number(scale.y)) ? Number(scale.y) : 1;
  image.style.left = `calc(50% + ${x * unitScale}px)`;
  image.style.top = `calc(50% + ${-y * unitScale}px)`;
  image.style.width = `${width * unitScale}px`;
  image.style.height = `${height * unitScale}px`;
  image.style.transform = `translate(${-pivotX * 100}%, ${-(1 - pivotY) * 100}%) scale(${scaleX}, ${scaleY})`;
}

function emotionDurationSeconds(emotion) {
  const asset = app.emotionAssets.get(normalizeAssetKey(emotion));
  return Math.max(0.1, Number(asset?.duration) || 1);
}

function cssColor(value) {
  const text = String(value || 'black').toLowerCase();
  const named = { black: '#000', white: '#fff', clear: 'rgba(0,0,0,0)', transparent: 'rgba(0,0,0,0)' };
  return named[text] || value;
}

function normalizeKey(value) {
  return String(value || '').toLowerCase().replace(/[^a-z0-9]+/g, '');
}

function normalizeMosaicMode(value) {
  const mode = normalizeKey(value || 'original');
  if (mode === 'off' || mode === 'none') return 'off';
  if (mode === 'mosaic' || mode === 'normal') return 'mosaic';
  if (mode === 'inverted' || mode === 'mosaicinsted' || mode === 'mosaicinstead') return 'inverted';
  return 'original';
}

function mosaicModeLabel(value) {
  const mode = normalizeMosaicMode(value);
  if (mode === 'mosaic') return 'Mosaic_';
  if (mode === 'inverted') return 'MosaicInsted_';
  if (mode === 'off') return 'off';
  return 'Original';
}

function live2dGroupPriority(group) {
  const index = L2D_GROUP_PRIORITY.indexOf(String(group || ''));
  return index >= 0 ? index : L2D_GROUP_PRIORITY.length;
}

function extractLive2DVoiceSuffix(voiceId) {
  const text = String(voiceId || '');
  if (!text) return '';
  const suffix = text.slice(text.lastIndexOf('_') + 1);
  return L2D_LIP_SYNC.suffixPattern.test(suffix) ? suffix : '';
}

function fileBase(path) {
  return String(path || '').split(/[\\/]/).pop().replace(/\.motion3\.json$/i, '');
}

function isNumericText(value) {
  return /^[-+]?(?:\d+\.?\d*|\.\d+)$/.test(String(value || '').trim());
}

function escapeHtml(value) {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function clamp(value, min, max) {
  return Math.max(min, Math.min(max, value));
}

function lerp(start, end, t) {
  return start + (end - start) * t;
}

function smoothStep(t) {
  const x = clamp(t, 0, 1);
  return x * x * (3 - 2 * x);
}


function initVolumeSliderControl() {
  window.app = window.app || {};
  window.app.config = window.app.config || {};
  const bgmSlider = document.getElementById('vol-bgm');
  const seSlider = document.getElementById('vol-se');
  const voiceSlider = document.getElementById('vol-voice');
  if (!bgmSlider && !seSlider && !voiceSlider) {
    return false; 
  }
  window.app.config.bgmVolume = bgmSlider ? parseFloat(bgmSlider.value) : 1.0;
  window.app.config.seVolume = seSlider ? parseFloat(seSlider.value) : 1.0;
  window.app.config.voiceVolume = voiceSlider ? parseFloat(voiceSlider.value) : 1.0;
  if (bgmSlider) document.getElementById('vol-bgm-txt').innerText = Math.round(bgmSlider.value * 100) + '%';
  if (seSlider) document.getElementById('vol-se-txt').innerText = Math.round(seSlider.value * 100) + '%';
  if (voiceSlider) document.getElementById('vol-voice-txt').innerText = Math.round(voiceSlider.value * 100) + '%';
  function applyLiveVolume(type, currentFactor) {    
    app.controller?.sound?.setLiveVolume(type, currentFactor);
  }
  if (bgmSlider && !bgmSlider._hasInit) {
    bgmSlider._hasInit = true;
    bgmSlider.addEventListener('input', (e) => {
      const val = parseFloat(e.target.value);
      window.app.config.bgmVolume = val;
      document.getElementById('vol-bgm-txt').innerText = Math.round(val * 100) + '%';
      applyLiveVolume('bgm', val);
    });
  }
  if (seSlider && !seSlider._hasInit) {
    seSlider._hasInit = true;
    seSlider.addEventListener('input', (e) => {
      const val = parseFloat(e.target.value);
      window.app.config.seVolume = val;
      document.getElementById('vol-se-txt').innerText = Math.round(val * 100) + '%';
      
      applyLiveVolume('se', val);
    });
  }
  if (voiceSlider && !voiceSlider._hasInit) {
    voiceSlider._hasInit = true;
    voiceSlider.addEventListener('input', (e) => {
      const val = parseFloat(e.target.value);
      window.app.config.voiceVolume = val;
      document.getElementById('vol-voice-txt').innerText = Math.round(val * 100) + '%';
      
      applyLiveVolume('voice', val);
    });
  }

  return true;
}


initVolumeSliderControl();
const volInitTimer = setInterval(() => {
  if (initVolumeSliderControl()) clearInterval(volInitTimer);
}, 500);

document.addEventListener('DOMContentLoaded', () => {
  const inspectPane = document.getElementById('inspectPane');
  const toggleBtn = document.getElementById('toggleInspectBtn');
  
  if (inspectPane && toggleBtn) {
    toggleBtn.addEventListener('click', (e) => {
      e.stopPropagation(); 
      inspectPane.classList.toggle('collapsed');
      if (inspectPane.classList.contains('collapsed')) {
        toggleBtn.innerText = '<'; 
      } else {
        toggleBtn.innerText = '>'; 
      }
      const fitBtn = document.getElementById('fitBtn');
      if (fitBtn) {
        fitBtn.click(); 
      }
      window.dispatchEvent(new Event('resize'));
    });
  }
});


const $=q=>document.querySelector(q), esc=escapeHtml;
let prefs={stars:[],progress:{},options:{}},tab='离线库',filter='全部场景',query='',person='',chain=[],saving=Promise.resolve(),idle,busy=false,noticeTimer;
const playing=()=>$('.reader-shell').dataset.view==='player';
const get=id=>app.index.stories.find(s=>s.id===id);
const fav=id=>prefs.stars.includes(id);
const pos=id=>prefs.progress[id]?.at??-1;
const chapter=s=>'第 '+Number(s.id.slice(8,10))+' 章 · '+(['','序幕','Live2D','尾声'][+s.id.at(-1)]||'剧情');
const nameEntry=s=>app.index.characterNames?.[s.id.slice(0,6)];
const displayName=s=>nameEntry(s)?.[app.language]||s.name||s.id;
const tags=s=>[s.cn?'中文 / 日文':'日文',s.voices?'语音':'',s.live?'Live2D':'剧情'].filter(Boolean).join('　');
function notice(text){
 const n=$('#notice');n.textContent=text;n.hidden=false;
 clearTimeout(noticeTimer);noticeTimer=setTimeout(()=>n.hidden=true,3200);
}
function save(){
 const body=JSON.stringify(prefs);
 saving=saving.then(async()=>{
  const response=await fetch('/api/state',{method:'POST',headers:{'Content-Type':'application/json'},body,keepalive:body.length<60000});
  if(!response.ok)throw Error('保存失败');
 }).catch(()=>notice('进度未写入，请检查 userdata 目录或重启播放器'));
}
function recordPosition(){
 if(!playing()||!app.story||app.current<0||app.story.id!==app.storyMeta.id)return;
 const id=app.story.id,cmd=app.script.commands[app.current];
 if(!cmd?.message&&app.current!==app.script.commands.length-1)return;
 if(pos(id)===app.current && prefs.last===id)return;
 prefs.last=id;prefs.progress[id]={at:app.current,time:Date.now(),pct:Math.round(100*(app.current+1)/app.script.commands.length)};save();
}
function portrait(c){
 if(catalogs.scanning){
  const cover=c?.rooms.find(x=>x.thumb)?.thumb;
  return cover?'<img class="groupCover" loading="lazy" src="'+esc(cover)+'">':'';
 }
 return c?.bodyPath?'<span class="character-portrait-wrap"><span class="character-portrait-stage"><span class="character-portrait-body"><img loading="lazy" class="character-portrait-body-image" src="'+c.bodyPath+'"><img loading="lazy" class="character-portrait-face-image" style="visibility:hidden"></span></span></span>':'';
}
function character(s){return app.characters.find(c=>c.id===storyCharacterId(s))}
function render(){
 const home=tab==='离线库',detail=!!person,resource=tab==='资源管理';
 document.querySelectorAll('#nav [data-tab]').forEach(b=>b.classList.toggle('selected',b.dataset.tab===tab));
 const hero=$('#hero'),filters=$('#filters');
 const s=detail?get(person):get(prefs.last)||app.index.stories.find(x=>x.live&&x.new&&x.thumb)||app.index.stories.find(x=>x.live)||app.index.stories[0];
 hero.hidden=managing||!s||!(home||detail);
 renderLibraryTools();
 if(!hero.hidden){
 const rooms=app.roomsByCharacter.get(storyCharacterId(s));
 const cover=s.thumb||rooms.find(x=>x.thumb)?.thumb;
 hero.style.setProperty('--cover',cover?'url("'+cover+'")':'none');
 hero.innerHTML='<div class="heroCopy"><small>◆　'+(detail?'角色档案　/　'+rooms.length+' 个场景':pos(s.id)>=0?'继续观看　/　'+prefs.progress[s.id].pct+'%':'本期精选　/　PC 新收录')+'</small><h1>'+esc(displayName(s))+'</h1><p>'+chapter(s)+'　 ·　 '+tags(s)+'</p>'+
 (detail?'<button class="gold" data-chain="'+s.id+'">▶　从头连续播放</button> <button data-tab="角色">所有角色</button>':'<button class="gold" data-play="'+s.id+'">▶　'+(pos(s.id)>=0?'继续播放':'立即播放')+'</button> <button data-person="'+s.id+'">角色详情　›</button>')+'</div>'+
 (detail?portrait(character(s)):'<div class="heroIndex">D O T　 /　'+s.id+'</div>');
 if(detail&&!catalogs.scanning)hydrateCharacterPortrait(hero,character(s));
 }
 filters.innerHTML=resource?'<h2>资源管理</h2>':(home?'':('<h2>'+esc(detail?'章节目录':tab)+'</h2>'))+
 (tab==='角色'&&!detail?'':['全部场景',...(catalogs.scanning?['未离线','已离线']:['最新收录']),'Live2D','中文','日文原版','剧情'].map(k=>'<button data-filter="'+k+'" class="'+(filter===k?'chosen':'')+'">'+k+'</button>').join(''))+
 '<span></span><input id="search" type="search" aria-label="搜索" placeholder="搜索角色或场景编号" value="'+esc(query)+'">';
 if(home){
  const action=document.createElement('button');
  action.dataset.action='manage';
  action.textContent=managing?'完成管理':'管理离线 CG';
  action.classList.toggle('chosen',managing);
  filters.prepend(action);
 }
 if(!resource)$('#search').oninput=e=>{query=e.target.value;cards()};
 cards();
}
function cards(){
 const grid=$('#grid'),index=app.index;
 grid.className='';
 if(tab==='资源管理'){renderReport(grid);return}
 let list=index.stories.filter(s=>[s.id,...(nameEntry(s)?.aliases||[s.name,s.alias])].some(x=>x.toLowerCase().includes(query.trim().toLowerCase())));
 if(person)list=list.filter(s=>s.id.slice(0,6)===person.slice(0,6));
 if(tab==='收藏')list=list.filter(s=>fav(s.id));
 if(tab==='最近观看')list=list.filter(s=>pos(s.id)>=0).sort((a,b)=>prefs.progress[b.id].time-prefs.progress[a.id].time);
 else if(!person)list.sort((a,b)=>Number(b.live)-Number(a.live)||Number(b.new)-Number(a.new)||b.id.localeCompare(a.id));
 if(filter!=='全部场景')list=list.filter(s=>({'未离线':s.new,'已离线':!s.new,'最新收录':s.new,Live2D:s.live,'中文':s.cn,'日文原版':!s.cn,'剧情':!s.live})[filter]);
 renderSelection(list);
 if(tab==='角色'&&!person){
 grid.className='people';const seen=new Set();
 list=list.filter(s=>{const id=storyCharacterId(s);if(seen.has(id))return false;seen.add(id);return true});
 grid.innerHTML=list.map(s=>'<button class="cast" data-person="'+s.id+'">'+portrait(character(s))+'<b>'+esc(displayName(s))+'</b><small>'+character(s).rooms.length+' 个场景</small></button>').join('');
 if(!catalogs.scanning)grid.querySelectorAll('.cast').forEach((b,i)=>hydrateCharacterPortrait(b,character(list[i])));
 }else grid.innerHTML=list.map(s=>'<div class="tile"><button class="art" data-play="'+s.id+'" title="'+s.id+'">'+(s.thumb?'<img loading="lazy" decoding="async" src="'+s.thumb+'">':portrait(character(s)))+'<em>'+ (catalogs.scanning?(s.new?'未离线 · ':'已离线 · '):s.new?'新 · ':'')+(s.live?'Live2D':'剧情')+'</em><i>▶</i><u style="width:'+(prefs.progress[s.id]?.pct||0)+'%"></u></button><button class="heart" data-star="'+s.id+'" aria-label="收藏">'+(fav(s.id)?'♥':'♡')+'</button><button class="caption" data-person="'+s.id+'">'+esc(displayName(s))+'　<small>'+chapter(s)+'</small></button><div class="sub">'+(s.cn?'中文 / 日文':'日文')+(s.voices?'　语音':'')+'　 ·　'+s.id+'</div>'+saveActions(s)+'</div>').join('');
 grid.querySelectorAll('.art .character-portrait-wrap').forEach(n=>hydrateCharacterPortrait(n.parentNode,character(get(n.parentNode.dataset.play))));
 if(!list.length)emptyGrid(grid);
}


function paintSeek(){
 const pct=100*Number(el.seek.value)/Math.max(1,Number(el.seek.max));
 el.seek.style.setProperty('--played',pct+'%');
}
function wake(){
 document.body.classList.remove('idle');clearTimeout(idle);
 if(playing())idle=setTimeout(()=>{
  if(el.settingsPanel.hidden&&!app.fastForward&&!el.seek.matches(':active'))document.body.classList.add('idle');
  else wake();
 },3000);
}
function syncTop(){
 const s=app.storyMeta;
 if(!s)return;
 $('#now').textContent=(catalogs.scanning?'游戏版　':'离线版　')+displayName(s)+'　/　'+chapter(s);
 $('#star').textContent=fav(s.id)?'♥ 已收藏':'♡ 收藏';
 $('#lang').textContent=app.language==='ja'?'日本語':!s.cn?'中文名 · 日文正文':s.partial?'部分中文':'中文';
}
function leaveCinema(){
 stopPlayerSession();chain=[];showView('characters');activateSource();
 document.body.classList.remove('quiet','idle','noText');$('#hide').textContent='隐藏对白';render();wake();
}
async function playScene(id,resume=true){
 if(busy)return;
 busy=true;wake();closeSettingsPanel();
 const at=resume&&prefs.progress[id]?.pct!==100?pos(id):-1;
 try{
  app.controller.sound.unlock();
  document.body.classList.add('loading');
  await loadStory(id,at);syncTop();
  if(playing()&&get(id).live&&!app.controller.live2d.ready)throw Error('模型加载失败');
 }catch(e){leaveCinema();notice('无法加载 '+id+'：'+e.message);console.error(e)}
 finally{busy=false;document.body.classList.remove('loading');wake()}
}
async function finishScene(){
 const auto=app.auto;stopAuto();
 if(chain.length){
  await playScene(chain.shift(),false);
  if(auto&&playing())toggleAuto();
 }else{notice('本场已结束');leaveCinema()}
}
function modal(html){
 $('#modal article').innerHTML=html;$('#modal').showModal();
}
function settings(){
 modal('<h2>播放偏好</h2><label>主角名 <input maxlength="32" id="userName"></label><label>默认语言 <select id="language"><option value="cn">中文优先</option><option value="ja">日文</option></select></label><p>角色名和对白同步切换。中文优先使用上游译文，缺译时使用日文。</p><p>空格 / →　下一句　　←　上一句<br>F　全屏　　M　动态马赛克　　H　隐藏界面　　Esc　返回<br>按住 Ctrl 快进 · 点击画面推进</p><button class="gold" id="apply">保存设置</button>');
 $('#userName').value=app.playerName;$('#language').value=app.language;
 $('#apply').onclick=()=>{
  const reload=app.language!==$('#language').value||app.playerName!==$('#userName').value.trim();
  prefs.language=app.language=$('#language').value;prefs.name=app.playerName=$('#userName').value.trim();
  save();$('#modal').close();if(reload)refreshLanguage();
 };
}
function historyPanel(){
 if(!app.script || seekSession?.loading)return;
 clearTimeout(app.autoTimer);
 $('#modal').addEventListener('close',queueAuto,{once:true});
 modal('<h2>对白回看</h2>'+app.script.messages.filter(m=>m.index<=app.current).map(m=>'<button class="line" data-jump="'+m.index+'"><small>'+esc(replacePlayerName(m.speaker))+'</small>'+esc(replacePlayerName(m.message).replace(/<br\s*\/?>/gi,' '))+'</button>').join(''));
 $('#modal').scrollTop=$('#modal').scrollHeight;
}
async function initCinema(){
 Object.assign(prefs,await fetchJson('/api/state'));
 app.language=prefs.language||'cn';app.playerName=prefs.name??app.playerName;
 updateLanguageButtons();for(const c of app.characters)c.name=characterDisplayName(c.id);
 for(const key of ['vnSize','vnHeight']){
  const slider=$('#'+key);
  const update=()=>{
   const size=key==='vnSize';
   $('#playView').style.setProperty('--'+key,size?slider.value/10+'vmin':slider.value+'vh');
   $('#'+key+'Txt').textContent=slider.value+(size?'':'%');
  };
  slider.addEventListener('input',update);
  update();
 }
 for(const key of ['vol-bgm','vol-se','vol-voice','textOpacity','showProgress','vnSize','vnHeight']){
  const node=$('#'+key),prop=key==='showProgress'?'checked':'value',event=prop==='checked'?'change':'input';
  if(key in prefs.options){node[prop]=prefs.options[key];node.dispatchEvent(new Event(event))}
  node.addEventListener(event,()=>{prefs.options[key]=node[prop];save()});
 }
 el.mosaicMode.checked=prefs.options.dynamicMosaic===true;
 setAspect169Mode(!!prefs.fill);
 el.aspect169Btn.addEventListener('click',()=>{prefs.fill=app.aspect169;save()});
 $('#full').onclick=()=>document.fullscreenElement?document.exitFullscreen():document.documentElement.requestFullscreen();
 const skip=$('#skipBtn');
 skip.onpointerdown=e=>{
  if(busy||e.button!==0)return;
  skip.setPointerCapture(e.pointerId);
  startFastForward();
 };
 skip.onlostpointercapture=()=>stopFastForward();
 skip.onkeydown=e=>{if(e.key==='Enter'&&!busy)startFastForward()};
 skip.onkeyup=e=>{if(e.key==='Enter')stopFastForward()};
 skip.onblur=()=>stopFastForward();
 $('#quietBtn').onclick=()=>document.body.classList.add('quiet');
 $('#hide').onclick=()=>{
  const hidden=document.body.classList.toggle('noText');
  $('#hide').textContent=hidden?'显示对白':'隐藏对白';
 };
 el.stage.addEventListener('click',e=>{
  if(!document.body.matches('.quiet,.noText'))return;
  e.stopImmediatePropagation();
  document.body.classList.remove('quiet','noText');
  $('#hide').textContent='隐藏对白';
  wake();
 },true);
 el.seek.addEventListener('pointerdown',()=>clearTimeout(app.autoTimer));
 el.seek.addEventListener('lostpointercapture',()=>requestAnimationFrame(queueAuto));
 el.seek.addEventListener('input',()=>{
   paintSeek();
   el.position.textContent=(Number(el.seek.value)+1)+' / '+(Number(el.seek.max)+1);
 });
 $('#close').onclick=()=>$('#modal').close();
 $('#star').onclick=()=>toggleStar(app.storyMeta.id);
 $('#lang').onclick=toggleLanguage;
 $('#history').onclick=historyPanel;
 el.messageBox.onclick=()=>el.nextBtn.click();
 document.addEventListener('pointermove',wake);
 document.addEventListener('pointerdown',wake);
 document.addEventListener('click',e=>{
  const b=e.target.closest('button');if(!b)return;
  const d=b.dataset;
  if(handleLibraryButton(b))return;
  if(d.settings!==undefined)return settings();
  if(d.jump){$('#modal').close();return jumpTo(Number(d.jump))}
  if(d.star)return toggleStar(d.star);
  if(d.play){chain=[];return playScene(d.play)}
  if(d.chain){
   chain=character(get(d.chain)).rooms.map(s=>s.id);
   return playScene(chain.shift(),false);
  }
  if(d.filter){filter=d.filter;render();return}
  if(d.tab||d.person){
   exitManagement();
   if(d.tab&&d.tab!=='游戏扫描'&&!(d.tab==='角色'&&person))catalogs.source='offline';
   if(d.tab==='游戏扫描')catalogs.source='game';
   activateSource();
   person=d.person||'';tab=d.tab||'角色';filter='全部场景';query='';
   render();$('#characterView').scrollTop=0;
  }
 });
 document.addEventListener('keydown',e=>{
  if(!playing()||$('#modal').open||e.ctrlKey||e.altKey)return;
  const key=e.key.toLowerCase();
  if(e.metaKey||e.isComposing||e.target.isContentEditable||e.target.matches?.('textarea,input[type=text],select'))return;
  if(key===' ' && e.target===el.mosaicMode)return;
  const op={m:()=>el.mosaicMode.click(),' ':()=>el.nextBtn.click(),arrowright:()=>el.nextBtn.click(),arrowleft:()=>el.prevBtn.click(),h:()=>document.body.classList.toggle('quiet'),f:()=>$('#full').click(),escape:()=>el.settingsPanel.hidden?leaveCinema():closeSettingsPanel()}[key];
  if(op){e.preventDefault();wake();if(!e.repeat&&!busy)op()}
 });
 render();
}
function toggleStar(id){
 prefs.stars=fav(id)?prefs.stars.filter(x=>x!==id):[...prefs.stars,id];save();
 if(playing())syncTop();else cards();
}

// Build dialogue checkpoints off the visible stage. Scene commands use the
// normal interpreter; models, textures and character metadata stay shared.
function copySeekScene(state) {
  const copy = {};
  for (const [name,value] of Object.entries(state)) {
    if (['characters','objects','prefabs','subimages','stills','backgrounds'].includes(name)) {
      copy[name] = Object.fromEntries(Object.entries(value).map(([tag,item])=>[tag,{...item}]));
    } else copy[name] = value && {...value};
  }
  return copy;
}

class SeekScene extends NovelModelScene {
  render() {}
  applyLayerTransforms() {}
  shakeAll() {}
  shakeTarget() {}
  stopShakeAll() {}
  jumpTarget() {}
  stopJumpTarget() {}
  reactCharacter() {}
  setBackground(rawName,applyCharaColor=true) {
    this.state.background={name:normalizeAssetKey(rawName),rawName,applyCharaColor};
  }
  setBackgroundColor(r,g,b,alpha) { this.state.backgroundColor={r,g,b,alpha,seconds:0}; }
  fadeSubImage(tag,from,to) {
    const item=this.target('subimages',tag);
    Object.assign(item,{alpha:normalizeAlpha(to),deleted:false,visible:normalizeAlpha(to)>0});
  }
  fadeStill(tag,visible) {
    Object.assign(this.target('stills',tag),{kind:'still',deleted:false,visible,alpha:visible?1:0});
  }
}

class DialogueIndex {
  constructor(script,controller) {
    this.script=script;
    this.frames=new Map();
    this.scene=new SeekScene(true);
    this.scene.assetCache=controller.scene.assetCache;
    this.live=controller.live2d;
    this.motions=new Map();
    this.tracks=new Map();
    this.effects=new Map();
    this.pending=[];
    this.multi=true;
    this.ui=true;
    this.voices=new Map();
    this.ctx=new NovelContext(app,{scene:this.scene,async:{stop(){},skip(){}}},0,true);
    this.ctx.defer=(cmd,opts)=>this.pending.push({cmd,opts});
    this.next=0;
    this.demand=-1;
  }

  motion(name) {
    const m=this.live.motionMap.get(normalizeKey(name));
    if (m?.data) this.motions.set(m.group||m.name,m);
    else if (/reset$/i.test(name)) {
      const prefix=normalizeKey(name.slice(0,-5));
      for (const group of this.motions.keys())
        if (prefix && normalizeKey(group).startsWith(prefix)) this.motions.delete(group);
    }
  }

  audio(type,args,cmd) {
    const channel=type.slice(0,3);
    const tag=args.string(1,type.includes('play')?channel:'');
    const key=channel+':'+tag;
    if (type.includes('play')) {
      const work=type.includes('workunit');
      const cue=args.string(work?4:2,cmd.cue||'');
      const volume=args.float(work?6:channel==='bgv'?3:4,channel==='bgv'?0:1);
      if (cue) this.tracks.set(key,{channel,tag,cue,volume});
      else this.tracks.delete(key);
    } else for (const [id,t] of this.tracks) {
      if (t.channel!==channel || (tag&&!isAllTag(tag)&&t.tag!==tag)) continue;
      if (type.endsWith('stop')) this.tracks.delete(id);
      else this.tracks.set(id,{...t,volume:args.float(3,1)});
    }
  }

  async reduce(cmd) {
    const type=baseCommandName(cmd.command), a=new NovelArguments(cmd);
    if (/^bg[mv]/.test(type)) return this.audio(type,a,cmd);
    if (/^(se(play|stop|fade|volume)|crossfade|transitioncrossfade|wait|loadvoice)/.test(type)) return;
    switch(type) {
      case 'cleanall': this.scene.reset(); this.effects.clear(); this.pending=[]; return;
      case 'cleanskip': this.effects.delete('linework'); return;
      case 'adultui': case 'uivisible': this.ui=a.on(1,true); return;
      case 'window': case 'messagetextwindow': return;
      case 'l2dshow':
        this.show=a.string(1,cmd.model||LIVE2D_TAG);
        if (!this.motions.has('Scene')) this.motion(this.live.findDefaultIdleMotion()?.name||'');
        return;
      case 'l2dhide': this.show=null; return;
      case 'l2dmotion':
        if (cmd.command.toLowerCase().startsWith('async')&&!isImmediateDelay(a.float(4,0)))
          this.pending.push({cmd,opts:{delay:a.float(4,0)}});
        else this.motion(a.string(1,cmd.motion||''));
        return;
      case 'l2dlipsyncmode': this.multi=['multi','true','1','on'].includes(normalizeKey(a.string(1,'multi'))); return;
      case 'voice': this.voices.set(a.string(1),a.on(2,true)); return;
      case 'voicestop': this.voices.clear(); return;
      case 'fade': case 'transitionfade': this.effects.set('fade',cmd); return;
      case 'screeneffect': this.effects.set(type+a.string(1),cmd); return;
      case 'colorfade': case 'blur': case 'linework': this.effects.set(type,cmd); return;
      case 'stopwait': case 'skipwait':
        this.pending=this.pending.filter(x=>a.string(1)&&x.opts.tag!==a.string(1)); return;
      default: await app.registry.execute(this.ctx,cmd);
    }
  }

  async checkpoint(cmd) {
    const i=cmd.index;
    const scene=this.dirty||!this.previous ? copySeekScene(this.scene.state) : this.previous;
    this.previous=scene;
    this.dirty=false;
    this.frames.set(i,{scene,show:this.show,multi:this.multi,ui:this.ui,
      motions:[...this.motions.values()],tracks:[...this.tracks.values()],
      effects:[...this.effects.values()],voices:new Map(this.voices),
      pending:this.pending.slice()});
    this.voices.clear();
    await this.finishLine();
  }

  async finishLine() {
    // Delayed expressions belong to this line, not its first frame.
    const delayed=this.pending.sort((a,b)=>a.opts.delay-b.opts.delay);
    this.pending=[];
    for (const {cmd} of delayed) {
      if (baseCommandName(cmd.command)==='l2dmotion') this.motion(cmd.args[0]);
      else {
        this.dirty=true;
        this.ctx.defer=null;
        try { await app.registry.execute(this.ctx,cmd); }
        finally { this.ctx.defer=(c,o)=>this.pending.push({cmd:c,opts:o}); }
      }
    }
  }

  // Reconstruct a missing checkpoint from the nearest earlier dialogue.
  // Run the same scene commands against detached state, never the live stage.
  async frameAt(index) {
    this.demand=index;
    if (!this.frames.has(index)) await this.ready;
    if (this.disposed || this.frames.has(index)) return this.frames.get(index);
    const partial=new DialogueIndex(this.script,app.controller);
    const prior=this.script.commands.findLast(c=>c.index<index&&this.frames.has(c.index));
    if (prior) {
      const frame=this.frames.get(prior.index);
      partial.next=prior.index+1;
      partial.scene.state=copySeekScene(frame.scene);
      partial.show=frame.show;
      partial.ui=frame.ui;
      partial.multi=frame.multi;
      partial.pending=frame.pending.slice();
      for (const m of frame.motions) partial.motions.set(m.group||m.name,m);
      for (const t of frame.tracks) partial.tracks.set(t.channel+':'+t.tag,t);
      for (const cmd of frame.effects) await partial.reduce(cmd);
      await partial.finishLine();
    }
    partial.demand=index;
    await partial.build(index);
    if (this.disposed) return;
    const frame=partial.frames.get(index);
    if (frame) this.frames.set(index,frame);
    return frame;
  }

  async build(end=Infinity) {
    const list=this.script.commands;
    while (!this.disposed && this.next<list.length && this.next<=end) {
      const cmd=list[this.next++];
      if (isTextPauseCommand(cmd.command)) await this.checkpoint(cmd);
      else {
        if (!/^(async)?(l2d|wait|bg[mv]|seplay|window)/i.test(cmd.command)) this.dirty=true;
        await this.reduce(cmd);
      }
      if (!(this.next%64)&&this.next>this.demand) await new Promise(r=>setTimeout(r,0));
    }
  }
}
 
function restoreLiveFrame(live,frame) {
  // Invalidate old animation callbacks without destroying PIXI or its assets.
  live.hide();
  for (const [group,n] of live.motionGeneration) live.motionGeneration.set(group,n+1);
  for (const queue of live.motionQueues.values()) queue.stopAllMotions?.();
  live.motionQueues.clear();
  for (const ids of live.groupParameterIds.values())
    for (const id of ids) live.setParameter(id,live.defaultParameterValue(id));
  live.heldParameters.clear();
  live.parameterLayers.clear();
  live.lastMotionByGroup.clear();
  live.currentMotion='';
  live.lipSyncModeMulti=frame.multi;
  for (const motion of frame.motions) {
    if (!live.model) break;
    live.currentMotion=motion.name;
    live.startParameterMotion(motion,{settled:true});
  }
  if (frame.show) live.show(frame.show);
}

// Start decoding the destination during fade-out. Keep references only
// through the swap so large portraits are not pinned in the dialogue index.
function prepareSeekImages(frame) {
  const state=frame.scene;
  const urls=new Set();
  if (state.background) urls.add(BG_DATA_ROOT+state.background.name+'.png');
  for (const item of Object.values(state.characters)) {
    if (!item.loaded || item.deleted || !item.visible) continue;
    urls.add(item.assetBase+item.asset.files.body);
    const face=app.controller.scene.characterFaceUrl(item);
    if (face) urls.add(face);
  }
  for (const bucket of ['objects','prefabs','subimages','stills']) {
    for (const item of Object.values(state[bucket]))
      if (item.imageSrc && item.visible && !item.deleted) urls.add(item.imageSrc);
  }
  return [...urls].map(url=>{
    const img=new Image();
    img.src=url;
    return img.decode().catch(()=>{});
  });
}

function restoreSeekScene(frame,decoding) {
  const {scene,screen,live2d,message}=app.controller;
  message.reset();
  message.setWindow(true,0);
  screen.reset();
  scene.stopShakeAll();
  scene.reset();
  document.body.dataset.uiVisible=String(frame.ui);
  const state=scene.state=copySeekScene(frame.scene);
  state.camera.seconds=state.backgroundTransform.seconds=0;
  for (const bucket of ['characters','objects','prefabs','subimages','stills'])
    for (const item of Object.values(state[bucket])) item.transitionSeconds=0;
  const bg=state.background, color=state.backgroundColor;
  if (bg) scene.setBackground(bg.rawName,bg.applyCharaColor);
  scene.setBackgroundColor(color.r,color.g,color.b,color.alpha,0);
  for (const cmd of frame.effects) {
    const a=new NovelArguments(cmd);
    switch(baseCommandName(cmd.command)) {
      case 'blur': screen.blur(a.on(1,false),a.string(2),0); break;
      case 'fade': screen.fade(a.string(1,'In'),a.string(2,'Black'),0); break;
      case 'transitionfade': screen.transitionFade(a.string(1),a.string(2,'Out'),a.string(3,'Black'),0); break;
      case 'screeneffect': screen.screenEffect(a.string(1),a.on(2,false),0,a.float(4,1)); break;
      case 'colorfade': screen.colorFade(0,...[2,3,4,5,6].map(i=>a.float(i,0))); break;
      case 'linework': screen.state.linework={on:a.on(1,true),color:a.string(2),style:a.string(3),seconds:0}; break;
    }
  }
  restoreLiveFrame(live2d,frame);
  scene.render();
  return Promise.allSettled([waitFrame(),...decoding]);
}

function restoreSeekSound(frame) {
  const sound=app.controller.sound;
  sound.stopAll();
  sound.pendingVoices=new Map(frame.voices);
  window._liveChannels={};
  for (const {cue,tag,volume,channel} of frame.tracks) {
    sound.play(cue,channel,tag,{loop:channel==='bgm',volume:volume*(window.app?.config?.bgmVolume??1)});
    window._liveChannels[tag]={type:'bgm',channel,currentCue:cue,origVolume:volume,soundModel:sound};
  }
}

let seekSession=null;
function clearSeekSession() {
  if (!seekSession) return;
  if (seekSession.index) seekSession.index.disposed=true;
  clearTimeout(seekSession.timer);
  seekSession.animation?.cancel();
  seekSession.cover.remove();
  seekSession=null;
}

function beginSeekSession() {
  clearSeekSession();
  const cover=document.createElement('div');
  cover.className='seek-curtain';
  cover.setAttribute('role','status');
  el.messageBox.after(cover);
  return seekSession={cover,loading:true,queued:null,serial:0,target:null};
}

async function shade(s,opacity,duration) {
  const from=Number(getComputedStyle(s.cover).opacity);
  s.animation?.cancel();
  s.cover.style.opacity=opacity;
  if (!duration || from===opacity) return;
  s.animation=s.cover.animate([{opacity:from},{opacity}],{duration,easing:'ease-in-out'});
  await s.animation.finished.catch(()=>{});
}

function seekLine(value) {
  const lines=app.script?.messages;
  return lines?.findLast(x=>x.index<=value)?.index??lines?.[0]?.index;
}

async function previousText() {
  if (!app.script || !seekSession || seekSession.loading) return;
  const before=seekSession.target??app.current;
  const target=app.script.commands.findLast(cmd=>cmd.index<before&&isTextPauseCommand(cmd.command));
  if (target) await replayTo(target.index,'previous');
}

function jumpTo(index) { return replayTo(index); }

async function replayTo(index,mode='seek') {
  const s=seekSession;
  if (!s) return;
  if (s.loading) { s.queued=index; return; }
  if (!isTextPauseCommand(app.script.commands[index]?.command)) index=seekLine(index);
  if (index==null || s.target===index) return;
  if (index===app.current && s.target==null && !app.running) {
    updatePosition();
    return;
  }
  const serial=++s.serial;
  const valid=()=>seekSession===s && serial===s.serial;
  const token=++app.runToken;
  ++app.asyncToken;
  s.target=index;
  stopFastForward(false);
  clearTimeout(app.autoTimer);
  app.running=true;
  const controller=app.controller;
  controller.async.reset();
  controller.sound.stopVoiceAll();
  controller.live2d.stopLipSync();
  clearTimeout(s.timer);
  s.timer=setTimeout(()=>{if(valid())s.cover.textContent='正在定位…'},500);
  const [outMs,inMs]=mode==='resume'?[0,0]:mode==='previous'?[50,70]:[120,180];
  try {
    const timeline=s.index;
    const fade=shade(s,1,outMs);
    const frame=await timeline.frameAt(index);
    if (!valid()) return;
    if (!frame) throw timeline.error||Error('没有找到目标对白');
    const decoding=prepareSeekImages(frame);
    await fade;
    if (!valid()) return;
    await restoreSeekScene(frame,decoding);
    if (!valid()) return;
    restoreSeekSound(frame);
    const ctx=new NovelContext(app,controller,token,false);
    for (const {cmd} of frame.pending) await app.registry.execute(ctx,cmd);
    if (!valid()) return;
    app.current=index;
    await app.registry.execute(ctx,app.script.commands[index]);
    if (!valid()) return;
    updatePosition();
    clearTimeout(s.timer);
    s.cover.textContent='';
    await shade(s,0,inMs);
  } catch(error) {
    if (valid()) {
      console.error(error);
      notice('定位失败：'+error.message);
      updatePosition();
    }
  } finally {
    if (valid()) {
      clearTimeout(s.timer);
      s.cover.textContent='';
      s.animation?.cancel();
      s.cover.style.opacity=0;
      s.target=null;
      app.running=false;
      queueAuto();
    }
  }
}

// Catalog controls stay mounted across source switches and task updates.
let visibleIds=[],pollTimer,dismissedTask=false,managing=false;
const removal=new Set();
function exitManagement(){
 managing=false;removal.clear();
}
function confirmRemoval(){
 const rows=app.index.stories.filter(row=>row.pc&&removal.has(row.id));
 if(!rows.length||catalogs.running)return;
 const ids=rows.map(s=>s.id);
 const names=rows.slice(0,5).map(s=>esc(displayName(s))+' · '+s.id).join('<br>');
 modal('<h2>删除 '+ids.length+' 段离线 CG？</h2><p>'+names+(ids.length>5?'<br>… 共 '+ids.length+' 段':'')+
  '</p><p>将删除所选剧情的本地文件、字幕和不再使用的公共素材。资源包、游戏缓存、收藏和进度会保留。删除后需要重新扫描游戏才能再次保存。</p>'+
  '<div class="actions"><button id="keepScenes" autofocus>取消</button><button class="danger" id="removeScenes">确认删除 '+ids.length+' 段</button></div>');
 $('#keepScenes').onclick=()=>$('#modal').close();
 $('#removeScenes').onclick=()=>{
  $('#modal').close();
  runLibraryTask(()=>request('delete',{ids}));
 };
}
function bindLibrary(){
 $('#gamePath').value=catalogs.path;
 $('#browseGame').onclick=async()=>{
  try{const v=await request('browse',{});if(v.game)$('#gamePath').value=v.game}
  catch(e){notice(e.message)}
 };
 $('#scanGame').onclick=()=>runLibraryTask(()=>request('scan',{game:$('#gamePath').value.trim()}));
 $('#grid').addEventListener('change',e=>{
  const id=e.target.dataset.select;
  if(!id)return;
  const selection=managing?removal:catalogs.selected;
  if(e.target.checked)selection.add(id);else selection.delete(id);
  updateSelection();
 });
 if(catalogs.running)pollTask();
}
function renderLibraryTools(){
 $('#scanPanel').hidden=tab!=='游戏扫描';
 $('#scanCount').textContent=catalogs.game.session?
  catalogs.game.stats.characters+' 位角色　/　'+catalogs.game.stories.length+' 段剧情':'尚未扫描';
 $('#scanGame').textContent=catalogs.game.session?'重新扫描':'扫描游戏';
 $('#sourceSwitch').hidden=!['角色','收藏','最近观看'].includes(tab);
 for(const b of document.querySelectorAll('[data-source]'))b.classList.toggle('chosen',b.dataset.source===catalogs.source);
 $('#bulk').hidden=true;
 renderTask();
}
function renderTask(){
 const panel=$('#tasks'),t=catalogs.task;
 panel.hidden=dismissedTask||t.phase==='idle'||!t.message;
 const counts=t.total&&t.kind!=='delete'?'　'+t.done+' / '+t.total+'　成功 '+t.success+'　失败 '+Object.keys(t.failed||{}).length:'';
 const errors=Object.entries(t.failed||{});
 panel.innerHTML='<div class="actions"><strong>'+esc(t.message||'')+'</strong><span>'+counts+'</span>'+
  (catalogs.running?(t.committing?'':'<button data-action="cancel">取消任务</button>'):'<button data-action="dismiss">关闭</button>')+'</div>'+
  (catalogs.running?'<progress '+(t.total?'max="'+t.total+'" value="'+t.done+'"':'')+'></progress>':'')+
  (errors.length?'<details><summary>查看失败明细</summary>'+errors.map(([id,msg])=>'<p>'+esc(id)+'　'+esc(msg)+'</p>').join('')+'</details>':'');
 for(const n of document.querySelectorAll('#scanGame,#browseGame,#gamePath,[data-save],[data-group],[data-action="sync"]'))n.disabled=catalogs.running;
}
async function runLibraryTask(start){
 if(catalogs.running)return;
 try{
  dismissedTask=false;
  catalogs.task=await start();
  renderTask();
  updateSelection();
  $('#characterView').scrollTop=0;
  pollTask();
 }catch(e){notice(e.message)}
}
async function pollTask(){
 clearTimeout(pollTimer);
 try{
  catalogs.task=await request('tasks');
  renderTask();
  if(catalogs.running){pollTimer=setTimeout(pollTask,550);return}
  const t=catalogs.task;
  await catalogs.refresh();
  if(t.kind==='scan'&&t.phase==='done'){
   $('#gamePath').value=catalogs.path;
   if(catalogs.scanning){query='';filter='全部场景'}
  }
  if(t.kind==='delete'&&t.phase==='done')exitManagement();
  if(t.kind==='save'&&t.phase==='done')catalogs.selected=new Set(Object.keys(t.failed));
  if(!playing()){activateSource();render()}
 }catch(e){notice(e.message);pollTimer=setTimeout(pollTask,2500)}
}
function saveActions(s){
 if(managing){
  if(!s.pc)return '<div class="saveRow"><small>PACK · 已保护</small></div>';
  return '<div class="saveRow"><label><input type="checkbox" data-select="'+s.id+'" '+(removal.has(s.id)?'checked':'')+'>选择删除</label></div>';
 }
 if(!catalogs.scanning)return '';
 const id=s.id;
 return '<div class="saveRow"><label><input type="checkbox" data-select="'+id+'" '+(catalogs.selected.has(id)?'checked':'')+'>选择</label>'+
  (s.missing?'<small>'+esc(s.missing)+'</small>':'<button data-save="'+id+'" '+(catalogs.running?'disabled':'')+'>'+(s.new?'保存离线':'更新离线')+'</button>')+
  '<button data-group="'+id+'" '+(catalogs.running?'disabled':'')+'>角色整组</button></div>';
}
function renderSelection(list){
 const bar=$('#bulk');
 if(managing){
  visibleIds=list.filter(s=>s.pc).map(s=>s.id);
  // Never keep a hidden selection when narrowing the deletion filter.
  const visible=new Set(visibleIds);
  for(const id of removal)if(!visible.has(id))removal.delete(id);
  bar.hidden=false;
  bar.innerHTML='<div class="actions"><span id="selectionCount"></span><button data-action="all">全选当前结果</button>'+
   '<button data-action="clear">取消选择</button><button class="danger" data-action="delete">删除所选</button></div>';
  updateSelection();
  return;
 }
 visibleIds=list.map(s=>s.id);
 bar.hidden=!catalogs.scanning||!catalogs.game.session;
 if(bar.hidden)return;
 bar.innerHTML='<div class="actions"><span id="selectionCount"></span><button data-action="all">全选当前结果</button>'+
  '<button data-action="clear">取消选择</button>'+(person?'<button data-group="'+person+'">保存角色整组</button>':'')+
  '<button class="gold" data-action="save">保存到离线库</button></div>';
 updateSelection();
}
function updateSelection(){
 const count=$('#selectionCount');
 if(!count||$('#bulk').hidden)return;
 if(managing){
  count.textContent='可删除 '+visibleIds.length+' 段　已选 '+removal.size+' 段　资源包已保护';
  $('[data-action="delete"]').disabled=!removal.size||catalogs.running;
  return;
 }
 if(!$('[data-action="save"]'))return;
 const ids=[...catalogs.selected];
 count.textContent='当前 '+visibleIds.length+' 段　已选 '+ids.length+' 段，其中已离线 '+ids.filter(i=>catalogs.saved.has(i)).length+' 段';
 $('[data-action="save"]').disabled=!ids.length||catalogs.running;
}
function handleLibraryButton(b){
 const d=b.dataset;
 if(d.action==='manage'){
  if(managing)exitManagement();else managing=true;
  render();
 }else if(d.action==='delete'){
  confirmRemoval();
 }else if(d.source){
  catalogs.source=d.source;filter='全部场景';person='';activateSource();render();
 }else if(d.save||d.group||d.action==='save'){
  const ids=d.group?catalogs.group(d.group):d.save?[d.save]:[...catalogs.selected];
  runLibraryTask(()=>catalogs.save(ids));
 }else if(d.action==='all'||d.action==='clear'){
  const selection=managing?removal:catalogs.selected;
  if(d.action==='all')visibleIds.forEach(id=>selection.add(id));
  else selection.clear();
  document.querySelectorAll('[data-select]').forEach(n=>n.checked=selection.has(n.dataset.select));
  updateSelection();
 }else if(d.action==='sync')runLibraryTask(()=>request('sync',{}));
 else if(d.action==='cancel'){
  b.disabled=true;b.textContent='等待当前文件完成…';
  request('tasks',{cancel:true}).catch(e=>notice(e.message));
 }else if(d.action==='dismiss'){dismissedTask=true;$('#tasks').hidden=true}
 else if((d.play||d.chain)&&catalogs.running&&catalogs.task.kind==='delete')notice('请等待删除完成');
 else if((d.play||d.chain)&&catalogs.scanning&&catalogs.running&&catalogs.task.kind==='scan')notice('请等待扫描完成');
 else return false;
 return true;
}
function emptyGrid(grid){
 const noLibrary=!app.index.stories.length;
 const msg=catalogs.scanning?'请先扫描游戏，扫描结果只在本次运行中保留。':'离线库暂时为空。扫描游戏后，选择喜欢的剧情保存到这里。';
 grid.innerHTML='<div class="empty">'+(noLibrary?msg:'没有符合条件的剧情')+
  (noLibrary&&tab!=='游戏扫描'?'　<button data-tab="游戏扫描">前往游戏扫描</button>':'')+'</div>';
}
function renderReport(grid){
 const t=catalogs.offline.stats,g=catalogs.game;
 const failures={...g.missing,...g.failed};
 grid.innerHTML='<section class="report"><h2>离线库　'+t.total+' 段剧情</h2><p>'+t.characters+' 位角色　 /　'+t.live+' 段 Live2D　 /　'+t.cn+' 段中文</p>'+
  '<p>迁移前请退出播放器，将整个 PlayerData 文件夹复制到新播放器目录。</p>'+
  '<button class="gold" data-tab="游戏扫描">游戏扫描</button><button data-action="sync" '+(catalogs.running?'disabled':'')+'>同步中文</button>'+
  '<h3>本次游戏扫描　'+(g.session?g.stories.length+' 段，缺件 '+Object.keys(failures).length+' 段':'尚未扫描')+'</h3>'+
  Object.entries(failures).map(([i,msg])=>'<p>'+esc(i)+'　'+esc(msg)+'</p>').join('')+'</section>';
}
