const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {JSDOM}=require('jsdom');
const root=path.join(__dirname,'../app/src/main/assets/web');
const tick=()=>new Promise(resolve=>setImmediate(resolve));

test('participants show only their actual approval modes and independent running states',async t=>{
 const dom=new JSDOM(fs.readFileSync(path.join(root,'index.html'),'utf8'),{runScripts:'outside-only'});
 t.after(()=>dom.window.close());const w=dom.window,d=w.document,calls=[];
 const state={approvalMode:'auto-review',agents:[
  {id:'claude',provider:'claude',name:'Claude',model:'m',mode:'write',approvalMode:'ask'},
  {id:'gemini',provider:'agy',name:'Gemini',model:'g',mode:'write',approvalMode:'ask'}],
  agentProviders:[{id:'claude',state:'ready',nativeAutoReview:true,models:[{id:'m'}]},
   {id:'agy',state:'ready',models:[{id:'g'}]}],
  agentRun:{active:['codex','claude','gemini'],states:{codex:'responding',claude:'working',gemini:'waiting'},queue:[]}};
 w.eval(fs.readFileSync(path.join(root,'agents-ui.js'),'utf8'));
 const ui=w.MobileCodexAgents.init({getState:()=>state,call:async(action,args)=>{calls.push({action,args});return {};},
  agentAvatar:(id,name)=>{const avatar=w.document.createElement('span');avatar.textContent=name;return avatar;},getCharacters:()=>({packs:[]}),closeFilePanel:()=>{},usageGauge:()=>d.createElement('div')});
 d.querySelector('#agents-toggle').click();
 for(const id of ['codex','claude','gemini'])d.querySelector('.agent-card[data-agent='+id+'] .agent-row').click();
 const options=label=>[...d.querySelector('select[aria-label="'+label+'"]').options].map(o=>o.value);
 assert.deepEqual(options('Claude 승인 방식'),['ask','remember-exact','auto-review','allow-all']);
 assert.deepEqual(options('Gemini 승인 방식'),['ask','remember-exact','allow-all']);
 assert.deepEqual(options('Codex 승인 방식'),['ask','auto-review','allow-all']);
 assert.equal(d.querySelector('[data-agent=claude].agent-card').dataset.status,'working');
 assert.equal(d.querySelector('[data-agent=gemini].agent-card').dataset.status,'waiting');
 const approval=d.querySelector('select[aria-label="Claude 승인 방식"]');
 approval.value='auto-review';approval.dispatchEvent(new w.Event('change'));await tick();
 assert.deepEqual(JSON.parse(JSON.stringify(calls.at(-1))),{action:'chat.agents.set',args:{agents:[{id:'claude',approvalMode:'auto-review'}]}});
 state.agents[0].approvalMode='auto-review';
 state.agentProviders[0].autoReviewUnavailableModels=['m'];ui.render();
 assert.deepEqual(options('Claude 승인 방식'),['','ask','remember-exact','allow-all']);
 assert.equal(d.querySelector('select[aria-label="Claude 승인 방식"]').value,'');
 assert.equal(state.agents[0].approvalMode,'auto-review','do not silently save a manual fallback');
 state.agents[1].mode='read';ui.render();
 assert.equal(d.querySelector('select[aria-label="Gemini 승인 방식"]').disabled,true);
});

test('peer task dashboard reports independent outcomes and cancels only the current chat',async t=>{
 const dom=new JSDOM(fs.readFileSync(path.join(root,'index.html'),'utf8'),{runScripts:'outside-only'});
 t.after(()=>dom.window.close());const w=dom.window,d=w.document,calls=[];
 const state={threadId:'chat-one',busy:true,agents:[{id:'claude',name:'Claude',model:'m',mode:'read'},{id:'gemini',name:'Gemini',model:'g',mode:'read'}],
  agentRun:{active:['gemini'],queue:[],peerTask:{phase:'review',source:'codex',tasks:[
    {target:'claude',task:'Review UI',status:'completed',result:'<b>Finding</b>'},
    {target:'gemini',task:'Review tests',status:'running',result:''}]}}};
 w.eval(fs.readFileSync(path.join(root,'agents-ui.js'),'utf8'));
 const ui=w.MobileCodexAgents.init({getState:()=>state,call:async(action,args)=>{calls.push({action,args});return {};},
  agentAvatar:(id,name)=>{const a=d.createElement('span');a.textContent=name;return a;},getCharacters:()=>({packs:[]}),closeFilePanel:()=>{},usageGauge:()=>d.createElement('div')});
 d.querySelector('#agents-toggle').click();
 let panel=d.querySelector('#agent-task-dashboard');
 assert.equal(panel.querySelector('progress').value,1);assert.equal(panel.querySelector('progress').max,2);
 assert.match(panel.textContent,/Finding/);assert.equal(panel.querySelector('b'),null);
 panel.querySelector('button').click();await tick();
 assert.deepEqual(JSON.parse(JSON.stringify(calls.at(-1))),{action:'chat.stop',args:{expectedThreadId:'chat-one'}});
 state.lastPeerTask={...state.agentRun.peerTask,phase:'cancelled',tasks:[state.agentRun.peerTask.tasks[0],{target:'gemini',task:'Review tests',status:'cancelled'}]};
 state.agentRun=null;state.busy=false;ui.render();
 panel=d.querySelector('#agent-task-dashboard');assert.equal(panel.querySelector('progress').value,2);assert.equal(panel.querySelector('button'),null);
});

test('team workflow is chat scoped, consented and locked while busy',async t=>{
 const dom=new JSDOM(fs.readFileSync(path.join(root,'index.html'),'utf8'),{runScripts:'outside-only'});
 t.after(()=>dom.window.close());const w=dom.window,d=w.document,calls=[];
 const state={threadId:'chat-one',agents:[{id:'claude',name:'Claude',mode:'write'}],teamMode:'manual'};
 let consent=false;w.confirm=()=>consent;
 w.eval(fs.readFileSync(path.join(root,'agents-ui.js'),'utf8'));
 const ui=w.MobileCodexAgents.init({getState:()=>state,call:async(action,args)=>{calls.push({action,args});if(action==='chat.team.set')state.teamMode=args.mode;return {};},
  agentAvatar:()=>d.createElement('span'),getCharacters:()=>({packs:[]}),closeFilePanel:()=>{},usageGauge:()=>d.createElement('div')});
 d.querySelector('#agents-toggle').click();
 let control=d.querySelector('#team-routing select');assert.ok(control);
 control.value='review';control.dispatchEvent(new w.Event('change'));await tick();
 assert.equal(state.teamMode,'manual');
 consent=true;control.value='review';control.dispatchEvent(new w.Event('change'));await tick();
 assert.deepEqual(JSON.parse(JSON.stringify(calls.filter(c=>c.action==='chat.team.set').at(-1))),{action:'chat.team.set',args:{expectedThreadId:'chat-one',mode:'review'}});
 state.busy=true;ui.render();assert.equal(d.querySelector('#team-routing select').disabled,true);
 state.busy=false;state.threadId='chat-two';state.teamMode='manual';ui.render();assert.equal(d.querySelector('#team-routing select').value,'manual');
});
