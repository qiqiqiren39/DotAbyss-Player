export async function request(route,body){
  const options=body ? {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)} : {cache:'no-store'};
  const res=await fetch('/api/'+route,options);
  if(!res.ok)throw Error('本地服务请求失败 '+res.status);
  const value=await res.json();
  if(value.error)throw Error(value.error);
  return value;
}

export class Catalogs {
  source='offline';
  selected=new Set();
  task={phase:'idle'};
  get scanning(){return this.source==='game'}
  get active(){return this.scanning?this.game:this.offline}
  get running(){return this.task.phase==='running'}
  get root(){return this.scanning?'/media/game/'+this.game.session+'/':'/media/offline/'}
  async refresh(){
    const [offline,scan,portraits]=await Promise.all([
      request('library'),request('scan'),fetch('/media/offline/data/chara/index.json').then(r=>r.json())
    ]);
    this.offline=offline;
    this.portraits=portraits.characters||[];
    this.path=scan.game;
    this.task=scan.task;
    if(this.game?.session!==scan.library?.session)this.selected.clear();
    this.game=scan.library||{stories:[],stats:{total:0},characterNames:{},missing:{},failed:{}};
    this.saved=new Set(offline.stories.map(s=>s.id));
    for(const lib of [this.offline,this.game]){
      const root=lib===this.game?'/media/game/'+lib.session+'/':'/media/offline/';
      for(const row of lib.stories){
        row.dataRoot=root;
        if(row.thumb)row.thumb=root+row.thumb.replace(/^media\//,'');
        if(lib===this.game)row.new=!this.saved.has(row.id);
      }
    }
  }
  prepare(id){
    return request('prepare',{id,session:this.game.session,source:this.source});
  }
  save(ids){
    return request('save',{session:this.game.session,ids});
  }
  group(id){
    return this.game.stories.filter(s=>s.id.startsWith(id.slice(0,6))).map(s=>s.id);
  }
}
