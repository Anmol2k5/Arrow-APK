// Shipped React screen, real eligibility/review handling. OS bridge is controlled;
// fresh authorization and actual dispatch are independently checked by the native suites.
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs'),Module=require('node:module');
const root=path.resolve(__dirname,'../..'),ts=require(root+'/mobile/node_modules/typescript'),React=require('react'),R=require('react-test-renderer');
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
for(const ext of ['.ts','.tsx'])require.extensions[ext]=(m,file)=>m._compile(ts.transpileModule(fs.readFileSync(file,'utf8'),{fileName:file,compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX,target:ts.ScriptTarget.ES2022}}).outputText,file);
const callbacks=new Map(),published=[],dismissed=[],owner='com.google.android.youtube';
let version='a'.repeat(64),routes=['AL','VL','FQ'],drafts=0,names={AL:'सुबह संगीत'},count=0,current=null,held=null;
const state={currentState:'active',addEventListener(k,fn){if(!callbacks.has(k))callbacks.set(k,new Set());callbacks.get(k).add(fn);return {remove(){callbacks.get(k).delete(fn);}}}};
const fixture={
 learnedRoutes:async p=>{assert.equal(p,owner);return {enabled:true,publicTabs:true,routes:[...routes],revision:version,names:{...names}};},
 mutateCalls:[],changeLearnedRoutes:async(_pkg,op)=>{fixture.mutateCalls.push(op);if(!op.startsWith('review:'+version+':'))return false;
   if(op.endsWith(':name:AL:Daily Study')){names.AL='Daily Study';version='e'.repeat(64);return true;}
   if(op.endsWith(':delete:AL')){routes=routes.filter(r=>r!=='AL');delete names.AL;version='1'.repeat(64);return true;}return false;},
 prepareLearnedRouteRepair:async(p,f,t)=>{assert.equal(p,owner);assert.equal(f,'AL');assert.equal(t,'VL');const id='a'.repeat(35)+(++count);current=id;if(held)await held.promise;return id;},
 confirmLearnedRouteRepair:async(p,id)=>{assert.equal(p,owner);if(id!==current)return false;current=null;names={VL:'सुबह संगीत'};published.push(id);return true;},
 dismissLearnedRouteRepair:async id=>{dismissed.push(id);if(id===current)current=null;}
};
const orig=Module._load;
Module._load=function(id,...rest){
 if(id==='react')return React;if(id==='react/jsx-runtime')return require(path.resolve(__dirname,'node_modules/react/jsx-runtime'));
 if(id==='react-native')return {View:'View',Text:'Text',TextInput:'Input',Pressable:'Button',AppState:state};
 if(id==='expo')return{requireOptionalNativeModule:()=>fixture};
 if(id==='./arrowTheme')return {useArrowTheme:()=>({colors:{}})};
 return orig.call(this,id,...rest);
};
const {LearnedRoutes}=require(root+'/mobile/src/LearnedRoutes.tsx'),all=x=>typeof x==='string'?x:(x.children||[]).map(all).join('');
(async()=>{
 let ui; const btn=label=>ui.root.findAllByType('Button').find(x=>all(x)===label);
 const tap=lbl=>R.act(async()=>{const b=btn(lbl);assert.ok(b,lbl);assert.ok(!b.props.disabled,lbl);b.props.onPress();});
 await R.act(async()=>{ui=R.create(React.createElement(LearnedRoutes,{pkg:owner,canDraft:true,onDraft:()=>{drafts++;}}));});
 const review='Review repair using Open Videos → Open Library';
 await tap(review);assert.ok(btn('Confirm nickname repair'));assert.deepEqual(published,[]);
 await tap('Discard repair');assert.equal(current,null);assert.deepEqual(published,[]);
 await tap(review); const stale=current;current=null;await tap('Confirm nickname repair');
 assert.ok(all(ui.root).includes('review expired'));assert.deepEqual(published,[]);
 let resolve;held={promise:new Promise(r=>{resolve=r;})};
 await tap(review);const blurred=current;await R.act(async()=>{for(const f of callbacks.get('blur'))f();});assert.ok(!btn('Confirm nickname repair'));
 await R.act(async()=>{resolve();});held=null;assert.ok(dismissed.includes(blurred));assert.notEqual(stale,blurred);
 await R.act(async()=>{for(const f of callbacks.get('focus'))f();});await tap(review);const wanted=current;
 await tap('Confirm nickname repair');assert.deepEqual(published,[wanted]);assert.ok(all(ui.root).includes('Nickname updated. Nothing ran.'));
 assert.ok(all(ui.root).includes('सुबह संगीत: Open Videos → Open Library'));
 assert.equal(drafts,0);
 // The same shape may have been deleted and learned again under a new enrollment.
 // A delayed edit from the previous display must not rename the new route.
 await tap('Name shortcut 1');await R.act(async()=>ui.root.findAllByType('Input').find(x=>x.props.accessibilityLabel==='Shortcut nickname').props.onChangeText('Daily Study'));
 const obsolete=version;version='d'.repeat(64);await tap('Save nickname');
 assert.equal(fixture.mutateCalls.at(-1),'review:'+obsolete+':name:AL:Daily Study');assert.ok(!names.AL);
 assert.ok(all(ui.root).includes('Nothing was changed.'));
 await tap('Name shortcut 1');await R.act(async()=>ui.root.findAllByType('Input').find(x=>x.props.accessibilityLabel==='Shortcut nickname').props.onChangeText('Daily Study'));
 await tap('Save nickname');assert.equal(names.AL,'Daily Study');
 const draftStale=btn('Draft shortcut 1').props.onPress;version='f'.repeat(64);
 await R.act(async()=>draftStale());assert.ok(all(ui.root).includes('shortcut changed. Review'));assert.equal(drafts,0);
 await tap('Draft shortcut 1');assert.equal(drafts,1); // editable draft only, never dispatch
 version='2'.repeat(64);await tap('Forget shortcut 1');assert.ok(routes.includes('AL'));
 assert.ok(all(ui.root).includes('Nothing was changed.'));await tap('Forget shortcut 1');assert.ok(!routes.includes('AL'));assert.ok(!names.AL);
 assert.equal(drafts,1);
 await R.act(async()=>ui.unmount());console.log('PASS rendered bilingual workflow repair: explicit two-stage review, discard, expiry, focus loss/late response, confirmed repair, stale rename/delete/draft rejection, current rename/delete, one editable draft; no phone action (Android bridge simulated).');
})().catch(e=>{console.error(e);process.exitCode=1;});
