// Run from the unpacked build. No persistent browser profile or state updates.
const {chromium}=require(process.env.PLAYWRIGHT_PATH||'playwright-core')
const {spawn}=require('child_process')
const fs=require('fs'), assert=require('assert/strict')
const mode=process.argv[2]
process.env.DOTABYSS_GAME=process.cwd()+'/staging/empty'
const server=spawn('tools/runtime/python.exe',['-B','-u','-X','utf8','-c',
 "import webbrowser,sys,runpy;sys.path.insert(0,'tools');webbrowser.open=print;runpy.run_path('tools/server.py',run_name='__main__')"],{windowsHide:true})
server.stderr.pipe(process.stderr)
async function test(){
 const url=await new Promise((ok,no)=>{server.stdout.once('data',s=>ok(s.toString().trim()));server.once('exit',no)})
 const browser=await chromium.launch({channel:'msedge',headless:true,args:['--enable-unsafe-swiftshader','--autoplay-policy=no-user-gesture-required']})
 try{
 const p=await browser.newPage()
 p.on('pageerror',err=>console.error(err.message))
 p.on('response',res=>{if(res.status()>=400&&res.url().includes('/media/'))console.error(res.status(),res.url())})
 await p.route('**/*',async route=>{
  const req=route.request()
  if(!req.url().startsWith(url))return route.abort()
  if(req.url().endsWith('/api/state')&&req.method()==='POST')return route.fulfill({status:204})
  if(req.url().endsWith('/src/app.js'))return route.fulfill({contentType:'text/javascript',body:fs.readFileSync('src/app.js','utf8')+'\nwindow.viewer={app,loadStory,stopPlayerSession};'})
  return route.continue()
 })
 await p.goto(url)
 await p.waitForFunction(()=>window.viewer?.app.controller && viewer.app.index?.stories?.length)
 const {stats,stories}=await p.evaluate(()=>viewer.app.index)
 console.log(stats)
 assert.deepEqual([stats.characters,stats.total,stats.live],mode==='public'?[94,801,267]:[104,886,295])
 const ids=['10010100012','10020100012','10250100012','10310100012','10510100012']
 if(mode==='private')ids.push(...stories.filter(x=>!x.pc&&x.live).map(x=>x.id))
 for(const id of ids){
  const a=await p.evaluate(async id=>{
   const {app,loadStory,stopPlayerSession}=viewer
   const start=performance.now()
   await loadStory(id)
   const live=app.controller.live2d
   if(!live.ready)throw Error('not ready '+id)
   const motions=[...new Set(live.motionMap.values())]
   if(motions.some(m=>!m.data))throw Error('missing curves '+id)
   const m=live.findDefaultIdleMotion()||motions[0]
   live.show();live.playMotion(m.name)
   await new Promise(ok=>requestAnimationFrame(()=>requestAnimationFrame(ok)))
   const ms=Math.round(performance.now()-start)
   const active=live.parameterLayers.size
   const cue=Object.values(app.story.audio.cues).find(c=>c.category==='voice')
   const audio=new Audio(live.basePath+cue.path)
   await audio.play();audio.pause()
   stopPlayerSession()
   return {id,ms,active,curves:motions.length}
  },id)
  console.log(JSON.stringify(a))
  assert(a.active&&a.curves)
 }
 }finally{await browser.close()}
}
test().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>server.kill())
