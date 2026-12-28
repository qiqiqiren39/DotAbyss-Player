// Only use a scratch installation. This test writes real offline scenes.
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const {spawn}=require('child_process');
const fs=require('fs'), assert=require('assert/strict');
if(!fs.existsSync('test-only.flag'))throw Error('Requires a test-only.flag in a disposable installation');
const server=spawn('tools/runtime/python.exe',['-B','-u','-X','utf8','-c',
 "import webbrowser,sys,runpy;sys.path.insert(0,'tools');webbrowser.open=print;runpy.run_path('tools/server.py',run_name='__main__')"],{windowsHide:true});
server.stderr.pipe(process.stderr);
async function test(){
 const url=await new Promise((ok,no)=>{server.stdout.once('data',s=>ok(s.toString().trim()));server.once('exit',no)});
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--enable-unsafe-swiftshader','--autoplay-policy=no-user-gesture-required']});
 try{
  const p=await browser.newPage({viewport:{width:1400,height:900}});
  p.setDefaultTimeout(90000);
  let errors=[],requests=[];
  p.on('pageerror',e=>{errors.push(e.message);console.log(e.message)});
  p.on('response',r=>{
    if(r.status()>=400){console.log('HTTP',r.status(),r.url());errors.push(r.url())}
    if(r.url().includes('/media/'))requests.push(r.url().slice(url.length));
  });
  await p.route('**/*',async route=>{
   const req=route.request();
   if(!req.url().startsWith(url))return route.abort();
   if(req.url().endsWith('/src/app.js'))return route.fulfill({contentType:'text/javascript',body:fs.readFileSync('src/app.js','utf8')+'\nwindow.test={app,catalogs,jumpTo,playing};'});
   return route.continue();
  });
  await p.goto(url);
  await p.waitForSelector('#search');
  assert.equal(await p.evaluate(()=>test.catalogs.game.stories.length),0);
  console.log('Cold start',await p.locator('.tile').count());
  const tap=q=>p.locator(q).first().click();
  const select=id=>p.fill('#search',id);
  const done=async()=>{await p.waitForFunction(()=>!test.catalogs.running&&test.catalogs.task.phase!=='idle');console.log(await p.innerText('#tasks'))};
  const play=async(id,source)=>{
   await select(id);
   requests=[];
   await tap('[data-play="'+id+'"]');
   await p.waitForFunction(id=>test.playing()&&!document.body.classList.contains('loading')&&test.app.story?.id===id,id);
   const ok=await p.evaluate(async id=>{
    const {app}=test;
    const cue=Object.values(app.story.audio.cues).find(c=>c.category==='voice');
    if(cue){const a=new Audio(app.storyMeta.dataRoot+id+'/'+cue.path);await a.play();a.pause()}
    await test.jumpTo(app.script.messages[4].index);
    return [app.storyMeta.dataRoot,app.controller.live2d.ready,app.current,app.script.bilingual.length];
   },id);
   console.log(id,ok);
   assert(ok[0].startsWith('/media/'+source+'/'));
   assert(requests.some(x=>x.includes('/'+id+'/story.json')&&x.startsWith('media/'+source+'/')));
   assert(!requests.some(x=>x.includes('/story.json')&&!x.startsWith('media/'+source+'/')));
   if(id.endsWith('2'))assert(ok[1]);
   await tap('#lang');await tap('#lang');
   await p.keyboard.press('ArrowRight');
   await p.keyboard.press('ArrowLeft');
   await p.keyboard.press('Escape');
   await p.waitForSelector('#search');
  };
  await tap('#nav [data-tab="游戏扫描"]');
  await tap('#scanGame');
  await p.waitForFunction(()=>test.catalogs.game.stories.length>0);
  await done();
  assert.equal(await p.locator('.tile').count(),801);
  await select('罗莎');
  assert(await p.locator('.tile').count()>=3);
  await tap('[data-action="all"]');
  assert.equal(await p.locator('[data-select]:checked').count(),await p.locator('.tile').count());
  await tap('[data-action="clear"]');
  const before=await p.evaluate(()=>test.catalogs.offline.stories.length);
  for(const id of ['10010100011','10010100012'])await play(id,'game');
  assert.equal(await p.evaluate(()=>test.catalogs.offline.stories.length),before);
  await select('1001010001');
  await tap('[data-select]');await tap('[data-select="10010100013"]');
  await tap('[data-action="save"]');
  await p.waitForFunction(()=>test.catalogs.task.kind==='save'&&test.catalogs.task.phase==='done');
  await done();
  assert.equal(await p.evaluate(()=>test.catalogs.task.success),2);
  await select('100101');
  await tap('[data-group]');
  await p.waitForFunction(()=>test.catalogs.running);
  await done();
  assert.equal(await p.evaluate(()=>test.catalogs.task.success),await p.locator('.tile').count());
  await tap('#nav [data-tab="离线库"]');
  for(const id of ['10010100011','10010100012','10010100013'])await play(id,'offline');
  await select('10010100011');
  await tap('[data-person="10010100011"]');
  await tap('[data-chain]');
  await p.waitForFunction(()=>test.playing()&&!document.body.classList.contains('loading'));
  await p.keyboard.press('f');
  await p.waitForFunction(()=>!!document.fullscreenElement);
  await p.keyboard.press('f');
  await p.waitForFunction(()=>!document.fullscreenElement);
  await p.keyboard.down('Control');
  await p.waitForTimeout(250);
  await p.keyboard.up('Control');
  await p.keyboard.press('Escape');
  await p.waitForSelector('#search');
  await tap('#nav [data-tab="最近观看"]');
  await tap('[data-source="game"]');
  assert(await p.locator('.tile').count()>=3);
  await tap('#nav [data-tab="游戏扫描"]');
  await tap('[data-action="all"]');
  await tap('[data-action="save"]');
  await p.waitForFunction(()=>test.catalogs.running);
  await tap('[data-action="cancel"]');
  await done();
  assert.equal(await p.evaluate(()=>test.catalogs.task.phase),'cancelled');
  assert.deepEqual(errors,[]);
  console.log('OK: scan, playback, selection, group, save, cancellation');
 }finally{await browser.close()}
}
test().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>server.kill());
