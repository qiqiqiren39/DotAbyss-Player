// Verify that a fresh browser and a new launcher process share only PlayerData.
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core');
const {spawn}=require('child_process');
const fs=require('fs'),assert=require('assert/strict');
assert(fs.existsSync('test-only.flag'));
const id='10010100011';
async function run(browser,initial){
  const processHandle=spawn('tools/runtime/python.exe',['-B','-u','-X','utf8','-c',
    "import webbrowser,sys,runpy;sys.path.insert(0,'tools');webbrowser.open=print;runpy.run_path('tools/server.py',run_name='__main__')"],
    {windowsHide:true,env:{...process.env,DOTABYSS_GAME:'Z:/unavailable'}});
  processHandle.stderr.pipe(process.stderr);
  const page=await browser.newPage();
  try{
    const url=await new Promise((ok,no)=>{processHandle.stdout.once('data',b=>ok(b.toString().trim()));processHandle.once('exit',no)});
    await page.route('**/*',route=>route.request().url().startsWith(url)?route.continue():route.abort());
    await page.goto(url);
    await page.waitForSelector('#search');
    const scan=await page.evaluate(()=>fetch('/api/scan').then(r=>r.json()));
    assert.equal(scan.library,null);
    const state=()=>page.evaluate(()=>fetch('/api/state').then(r=>r.json()));
    const original=await state();
    assert(original.progress[id]);
    if(initial){
      if(!original.stars.includes(id))await page.click('[data-star="'+id+'"]');
      await page.evaluate(()=>{
        const vol=document.getElementById('vol-voice');
        vol.value='0.37';vol.dispatchEvent(new Event('input'));
      });
      await page.waitForFunction(async id=>{
        const data=await fetch('/api/state').then(r=>r.json());
        return data.stars.includes(id)&&data.options['vol-voice']==='0.37';
      },id);
    }else{
      assert(original.stars.includes(id));
      assert.equal(await page.inputValue('#vol-voice'),'0.37');
      await page.click('#nav [data-tab="收藏"]');
      await page.click('#grid [data-play="'+id+'"]');
      await page.waitForSelector('body:not(.loading) .reader-shell[data-view="player"]');
      await page.keyboard.press('Escape');
    }
  }finally{await page.close();processHandle.kill()}
}
(async()=>{
  const browser=await chromium.launch({channel:'msedge',headless:true,args:['--enable-unsafe-swiftshader']});
  try{await run(browser,true);await run(browser,false);console.log('OK: restart, no scan, volume, progress, favorites, offline playback')}
  finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
