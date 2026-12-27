// Store video only (debug build, branch store-preview-draft)
(function(){try{
 window["ga-disable-G-5LHD95P9HE"]=true;
 localStorage.setItem("lang","ar");localStorage.setItem("langAsked","1");localStorage.setItem("tourDone","1");
 if(DEMO_CLOCK){ // show the app a few minutes before Maghrib, same as the clock on the status bar
  const R=Date,n=new R(),t=new R(n);t.setHours(DEMO_CLOCK[0],DEMO_CLOCK[1],5,0);
  const off=t-n; const base=R.now();
  window.Date=new Proxy(R,{construct(T,a){return a.length?new T(...a):new T(R.now()+off)},apply(){return new R(R.now()+off).toString()},get(T,k){return k==="now"?()=>R.now()+off:Reflect.get(T,k)}});
 }
 const W=ms=>new Promise(r=>setTimeout(r,ms));
 const tap=e=>{if(!e)return;e.style.transition="transform .12s";e.style.transform="scale(.96)";setTimeout(()=>{e.style.transform="";e.click()},160)};
 const glide=(to,ms)=>new Promise(r=>{const a=scrollY,s=performance.now();(function f(t){const p=Math.min(1,(t-s)/ms),q=p<.5?2*p*p:1-Math.pow(-2*p+2,2)/2;window.scrollTo(0,a+(to-a)*q);p<1?requestAnimationFrame(f):r()})(s)});
 const $q=s=>document.querySelector(s);
 addEventListener("load",async()=>{ if(window.top!==window)return; if(window.OFFP)OFFP.ask=()=>{};
  await W(10000); SCENE });
}catch(e){}})();
