// Destructive regression test for a disposable full v2 migration snapshot.
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const {spawn}=require('child_process');
const fs=require('fs'),assert=require('assert/strict');
assert(fs.existsSync('test-only.flag'),'Requires a disposable installation');
const server=spawn('tools/runtime/python.exe',['-B','-u','-X','utf8','-c',
 "import webbrowser,sys,runpy;sys.path.insert(0,'tools');webbrowser.open=print;runpy.run_path('tools/server.py',run_name='__main__')"],{windowsHide:true});
server.stderr.pipe(process.stderr);
const state='PlayerData/userdata/library.json';
const before=fs.readFileSync(state);
const lib=()=>JSON.parse(fs.readFileSync('PlayerData/offline/library.json'));
async function run(){
 const url=await new Promise((ok,no)=>{server.stdout.once('data',s=>ok(s.toString().trim()));server.once('exit',no)});
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--enable-unsafe-swiftshader']});
 try{
  const p=await browser.newPage();
  const errors=[];
  p.setDefaultTimeout(90000);
  p.on('pageerror',e=>errors.push(String(e)));
  await p.route('**/*',route=>{
   if(!route.request().url().startsWith(url))return route.abort();
   if(route.request().method()==='POST'&&route.request().url().endsWith('/api/state'))return route.fulfill({status:204});
   return route.continue();
  });
  const click=q=>p.locator(q).click();
  await p.goto(url);
  await click('[data-action="manage"]');
  assert.equal(await p.locator('[data-select]').count(),801);
  assert.equal(await p.locator('.saveRow small').count(),85);
  const post=ids=>p.evaluate(async ids=>(await fetch('/api/delete',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({ids})})).json(),ids);
  for(const ids of [[],['10350100012'],['10010100011','10350100012'],['../packs']])assert((await post(ids)).error);
  await click('[data-action="all"]');
  await p.fill('#search','1001010001');
  assert.equal(await p.locator('[data-select]:checked').count(),3);
  await click('[data-action="clear"]');
  await click('[data-select="10010100012"]');
  await click('[data-action="delete"]');
  await click('#keepScenes');
  assert.equal(lib().stories.length,801);
  const remove=async count=>{
   await click('[data-action="delete"]');
   await click('#removeScenes');
   await p.waitForFunction(count=>document.querySelector('#tasks').textContent.includes('已删除 '+count+' 段')&&document.querySelector('[data-action="manage"]').textContent==='管理离线 CG',count);
   console.log(await p.innerText('#tasks'));
  };
  await remove(1);
  assert.equal(lib().stories.length,800);
  assert(!fs.existsSync('PlayerData/locale/10010100012.json'));
  const next=lib().stories.find(r=>r.id==='10010100011');
  assert.equal(next.thumb,'media/10010100011/thumb.png');
  assert((await p.request.get(url+'media/offline/10010100011/thumb.png')).ok());
  assert((await p.request.get(url+'media/offline/10010100011/story.json')).ok());
  assert.equal((await p.request.get(url+'media/offline/10010100012/story.json')).status(),404);
  await p.fill('#search','');
  await click('[data-action="manage"]');
  await click('[data-action="all"]');
  assert.equal(await p.locator('[data-select]:checked').count(),800);
  await remove(800);
  assert.equal(lib().stories.length,0);
  assert.equal(await p.locator('.tile').count(),85);
  await p.reload();
  await p.waitForSelector('#search');
  assert.equal(await p.locator('.tile').count(),85);
  assert.deepEqual(fs.readFileSync(state),before);
  assert.deepEqual(errors,[]);
  console.log('OK: PACK protection, filtered selection, cancel, shared cover, bulk deletion, reload');
 }finally{await browser.close()}
}
run().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>server.kill());
