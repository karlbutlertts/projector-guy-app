const fs=require('fs'),vm=require('vm'),assert=require('assert/strict');
const code=fs.readFileSync('app/src/main/assets/setup-routing.js','utf8');
function run(session,model,capabilities={}) { const calls=[];const c={window:{},loadSession:()=>session,selectModel:m=>calls.push(['normal',m]),saveModel:m=>calls.push(['saved',m]),localStorage:{getItem:()=> 'customer'},Date};c.window.AndroidBridge={has360Optimisation:()=>true,start360Setup:u=>calls.push(['360',u]),hasNavigationSoundControl:()=>true,startA5Setup:u=>calls.push(['a5',u]),...capabilities};vm.createContext(c);vm.runInContext(code,c);vm.runInContext(code,c);c.selectModel(model);return calls;}
assert.deepEqual(run(true,'360'),[['saved','360'],['360','customer']]);
assert.deepEqual(run(false,'360'),[['normal','360']]);
assert.deepEqual(run(Date.now()+60000,'360'),[['saved','360'],['360','customer']]);
assert.deepEqual(run(Date.now()-60000,'360'),[['normal','360']]);
assert.deepEqual(run(true,'a5pro'),[['saved','a5pro'],['a5','customer']]);
assert.deepEqual(run(true,'360',{has360Optimisation:()=>false}),[['normal','360']]);
assert.deepEqual(run(true,'other'),[['normal','other']]);
console.log('PASS: boolean and legacy activation; expired/inactive, A5, unsupported firmware, other models and repeated injection.');
