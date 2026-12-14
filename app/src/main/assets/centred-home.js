(()=>{if(window.pgCentredHomeVersion||typeof installedCode!=='function'||typeof renderHome!=='function')return;window.pgCentredHomeVersion=1;const style=document.createElement('style');style.id='pg-centred-home-style';style.textContent="html.pg-centred-active #stage{padding:0;}\nhtml.pg-centred-active #stage>.legal{display:none;}\n.pg-centred-home{position:relative;isolation:isolate;min-height:100vh;display:flex;flex-direction:column;justify-content:center;gap:30px;overflow:hidden;padding:34px 0;background:#080d17;}\n.pg-home-backdrop{position:absolute;z-index:-3;width:86%;height:100%;object-fit:contain;right:-4%;top:0;opacity:.18;pointer-events:none;}\n.pg-home-shade{position:absolute;inset:0;z-index:-2;background:linear-gradient(90deg,#080d17ee,#080d1760 65%,#080d1740),linear-gradient(0deg,#080d17dd,transparent 70%);pointer-events:none;}\n.pg-home-heading{display:flex;justify-content:space-between;padding:0 38px;color:#b0c3d8;font-size:12px;letter-spacing:.16em;}\n.pg-home-heading span{font-size:12px;letter-spacing:0;}\n.pg-centred-rail{scroll-behavior:auto !important;width:100%;min-width:0;align-items:center;padding:12px 38px;gap:18px;scroll-snap-type:none;}\n.pg-centred-rail::before,.pg-centred-rail::after{content:\"\";flex:1 0 0;}\n.pg-centred-rail .card{flex:0 0 168px;scroll-snap-align:none;}\n.pg-centred-rail .card-blurb,.pg-centred-rail .card-sub{display:none;}\n.pg-centred-rail .card-title{text-align:center;}\n.pg-centred-rail .card.pg-home-selected .card-art{outline:3px solid #dff7ff;outline-offset:4px;}\n.pg-home-selection{padding:0 32px;text-align:center;min-height:72px;}\n.pg-home-selection h2{font-size:30px;font-weight:700;letter-spacing:-.03em;margin:0 0 10px;}\n.pg-home-selection p{font-size:14px;color:#b5c5d8;margin:0;}\n.pg-home-hints{display:flex;flex-wrap:wrap;justify-content:space-between;gap:14px;padding:0 38px;color:#9eb1c8;font-size:12px;}\n@media(max-width:600px){.pg-centred-rail .card{flex-basis:130px;}.pg-centred-rail{padding-inline:20px;}.pg-home-heading,.pg-home-hints{padding-inline:20px;}.pg-home-selection h2{font-size:24px;}}\n";document.head.appendChild(style);
let centredPackage='';try{centredPackage=localStorage.getItem('pg_centred_last_app')||'';}catch(e){}
renderHome=function(){
  const all=openApps().filter(a=>!isProjectorGuyApp(a)&&a.packageName!=='com.google.android.gms');
  const installed=all.filter(a=>installedCode(a)!==null&&installedCode(a)>=0);
  const list=installed.length?installed:all;
  const selected=list.find(a=>a.packageName===centredPackage)||list[0];
  if(!selected)return '<div class="empty-note">Your apps will appear here when the catalogue loads.</div>';
  centredPackage=selected.packageName;
  const tiles=list.map((a,i)=>{
    const code=installedCode(a);
    return cardHtml(code!==null&&code>=0?{...a,versionCode:code}:a,i)
      .replace('class="card ', 'data-home-package="'+esc(a.packageName)+'" data-home-name="'+esc(a.name)+'" data-home-icon="'+esc(a.icon||'')+'" data-home-installed="'+(code!==null&&code>=0?'1':'0')+'" class="card ');
  }).join('');
  return '<section class="pg-centred-home" aria-label="Your apps">'+
    '<img id="pgHomeBackdrop" class="pg-home-backdrop" src="'+esc(selected.icon||'')+'" alt="" aria-hidden="true"><div class="pg-home-shade"></div>'+
    '<div class="pg-home-heading">YOUR APPS <span>'+list.length+' apps</span></div>'+
    '<div class="rail pg-centred-rail">'+tiles+'</div>'+
    '<div class="pg-home-selection" aria-live="polite"><h2 id="pgHomeName">'+esc(selected.name)+'</h2><p id="pgHomeStatus">Installed · OK to open</p></div>'+
    '<div class="pg-home-hints"><span>← → Choose an app</span><span>OK Open · Back Return</span></div></section>';
};
function selectCentredApp(tile){
  if(!tile)return;
  centredPackage=tile.dataset.homePackage;
  try{if(localStorage.getItem('pg_centred_last_app')!==centredPackage)localStorage.setItem('pg_centred_last_app',centredPackage);}catch(e){}
  document.querySelectorAll('[data-home-package]').forEach(el=>el.classList.toggle('pg-home-selected',el===tile));
  const image=document.getElementById('pgHomeBackdrop');
  if(image&&image.getAttribute('src')!==tile.dataset.homeIcon)image.src=tile.dataset.homeIcon;
  const name=document.getElementById('pgHomeName'),status=document.getElementById('pgHomeStatus');
  if(name)name.textContent=tile.dataset.homeName;
  if(status)status.textContent=tile.dataset.homeInstalled==='1'?'Installed · OK to open':'Available · OK to install';
  const rail=tile.closest('.pg-centred-rail');
  if(rail){const a=tile.getBoundingClientRect(),b=rail.getBoundingClientRect();rail.scrollLeft+=(a.left+a.width/2)-(b.left+b.width/2);}
}
const centredSetView=setView;
setView=function(view,options){
  centredSetView(view,options);
  document.documentElement.classList.toggle('pg-centred-active',view==='home');
  if(view==='home')requestAnimationFrame(()=>selectCentredApp(Array.from(document.querySelectorAll('[data-home-package]')).find(el=>el.dataset.homePackage===centredPackage)));
};
document.addEventListener('focusin',e=>{const tile=e.target.closest('[data-home-package]');if(tile){selectCentredApp(tile);requestAnimationFrame(()=>selectCentredApp(tile));}});
document.addEventListener('click',e=>selectCentredApp(e.target.closest('[data-home-package]')));
if(!shell.classList.contains('hidden'))refreshView();

window.addEventListener('resize',()=>requestAnimationFrame(()=>selectCentredApp(document.querySelector('.pg-home-selected'))));

document.addEventListener('keydown',event=>{
  if(currentView!=='home'||!['ArrowLeft','ArrowRight'].includes(event.key))return;
  const active=document.activeElement,tiles=Array.from(document.querySelectorAll('[data-home-package]'));
  if(!tiles.length)return;
  let next;
  if(active&&active.closest('#sidebar')&&event.key==='ArrowRight')next=tiles.find(el=>el.dataset.homePackage===centredPackage)||tiles[0];
  else if(active&&active.matches('[data-home-package]')){
    const i=tiles.indexOf(active),index=i+(event.key==='ArrowRight'?1:-1);
    next=index<0?sidebar.querySelector('[data-view="home"]'):tiles[Math.min(index,tiles.length-1)];
  }
  if(next){event.preventDefault();event.stopImmediatePropagation();next.focus({preventScroll:true});if(next.matches('[data-home-package]'))selectCentredApp(next);}
},true);

})();
