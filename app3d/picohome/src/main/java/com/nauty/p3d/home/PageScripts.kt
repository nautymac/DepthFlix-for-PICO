package com.nauty.p3d.home

/** JavaScript snippets run in the page. Kept in one place so they are easy to review. */
internal object PageScripts {

    /**
     * Picks the largest video on the page and arms a one-shot listener that puts it into
     * fullscreen on the next tap. The Fullscreen API only works inside a user gesture, so the app
     * follows this with a tap on the video. Returns "novideo", "error:..", or
     * "armed:<x>:<y>" where x and y are the video centre as fractions of the viewport.
     *
     * On YouTube it is the site's own button that gets pressed. The site moves its player about when
     * the window gets narrower, which the stereo screen's is, and a video moved leaves fullscreen;
     * it keeps still only when it knows of the fullscreen itself.
     */
    const val ARM_FULLSCREEN =
        """
(function(){
 try{
  var vs=Array.prototype.slice.call(document.querySelectorAll('video'));
  if(!vs.length) return 'novideo';
  vs.sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight;});
  var v=vs[0]; window.__sb3dVideo=v;
  if(window.__sb3dCleanup){ try{window.__sb3dCleanup();}catch(e){} }
  var evs=['pointerdown','mousedown','touchstart','pointerup','mouseup','touchend','click'];
  var done=false, pressing=false;
  var own=v.closest&&v.closest('.html5-video-player'); own=own&&own.querySelector('.ytp-fullscreen-button');
  function cleanup(){ evs.forEach(function(n){document.removeEventListener(n,h,true);}); window.__sb3dCleanup=null; }
  function go(){
    if(done) return; done=true;
    try{
      if(own){pressing=true; own.click(); pressing=false; return;}
      var f=v.requestFullscreen||v.webkitRequestFullscreen||v.webkitEnterFullscreen;
      var p=f.call(v);
      if(p&&p.catch) p.catch(function(){done=false;});
    }catch(x){done=false;}
  }
  function h(e){
    if(pressing) return;
    e.stopImmediatePropagation();
    if(e.type==='pointerup'||e.type==='touchend'||e.type==='click') go();
    if(e.type==='click'){ e.preventDefault(); cleanup(); }
  }
  evs.forEach(function(n){document.addEventListener(n,h,true);});
  window.__sb3dCleanup=cleanup;
  setTimeout(cleanup,2000);
  var r=v.getBoundingClientRect();
  var x=(r.left+r.width/2)/Math.max(1,window.innerWidth);
  var y=(r.top+r.height/2)/Math.max(1,window.innerHeight);
  return 'armed:'+x+':'+y;
 }catch(e){return 'error:'+e;}
})()
"""

    const val PRIME_NEXT = "atvwebplayersdk-next-episode-button"

    private const val SKIP_BUTTONS =
        "[class*=atvwebplayersdk-skipelement-button],[class*=atvwebplayersdk-nextupcard-button],.ytp-skip-ad-button"

    private const val FIND_VIDEO =
        "var fe=document.fullscreenElement;" +
            "var v=(fe&&fe.tagName==='VIDEO')?fe:document.querySelector('#movie_player video')||(fe&&fe.querySelector&&fe.querySelector('video'))||" +
            "window.__sb3dVideo||document.querySelector('video');"

    const val TOGGLE_PLAY =
        "(function(){$FIND_VIDEO if(!v)return 'novideo'; if(v.paused){v.play();return 'playing';} v.pause(); return 'paused';})()"

    const val PAUSE = "(function(){$FIND_VIDEO if(v)v.pause();})()"

    fun seekBy(seconds: Int): String =
        "(function(){$FIND_VIDEO if(!v)return 'novideo'; v.currentTime=Math.max(0,v.currentTime+($seconds)); return ''+v.currentTime;})()"

    const val EXIT_FULLSCREEN =
        "(function(){try{if(document.fullscreenElement&&document.exitFullscreen)document.exitFullscreen();}catch(e){}})()"

    /** See [PlayerState]. Returns an object, or null without a video. */
    const val STATE =
        """
(function(){
 $FIND_VIDEO
 if(!v) return null;
 function text(s){var r=[];document.querySelectorAll(s).forEach(function(e){var t=(e.innerText||'').trim();if(t&&r.indexOf(t)<0)r.push(t);});return r.join('\n');}
 function shown(e){return !!e&&e.getBoundingClientRect().width>0;}
 var skip=Array.prototype.slice.call(document.querySelectorAll('$SKIP_BUTTONS')).filter(shown)[0];
 var ep=text('.atvwebplayersdk-episode-info'), title=text('.atvwebplayersdk-title-text');
 if(!title&&/(^|\.)youtube\.com${'$'}/.test(location.hostname)) title=document.title.replace(/^\(\d+\) /,'').replace(/ - YouTube${'$'}/,'');
 return {t:v.currentTime, d:v.duration, paused:v.paused,
  prime:!!document.getElementById('dv-web-player'),
  awake:!!document.getElementById('atvwebplayersdk-settings-button'),
  title:ep?title+'  ·  '+ep:title,
  cap:text('.atvwebplayersdk-captions-text')||(fe&&fe.tagName!=='VIDEO'?'':text('.ytp-caption-segment')),
  skip:skip?((skip.innerText||skip.getAttribute('aria-label')||'').trim().split('\n')[0]):'',
  next:!!document.getElementById('$PRIME_NEXT')};
})()
"""

    const val CLICK_SKIP =
        "(function(){var b=Array.prototype.slice.call(document.querySelectorAll('$SKIP_BUTTONS'))" +
            ".filter(function(e){return e.getBoundingClientRect().width>0;})[0]; if(b)b.click(); return !!b;})()"

    fun seekTo(seconds: Float): String =
        "(function(){$FIND_VIDEO if(!v)return 'novideo'; v.currentTime=$seconds; return ''+v.currentTime;})()"

    fun setSpeed(rate: Float): String =
        "(function(){$FIND_VIDEO if(v)v.playbackRate=$rate; return v?v.playbackRate:0;})()"

    const val SPEED = "(function(){$FIND_VIDEO return v?v.playbackRate:0;})()"

    // ---- Prime Video's own player -------------------------------------------------------------
    //
    // Only its video is in fullscreen, so its controls are never seen; they are worked from here.
    // The ids were read off the page on 2026-12-17. Where one is missing nothing happens.

    /** Its controls are on the page only for a few seconds after the mouse moved. */
    const val PRIME_WAKE =
        """
(function(){
 var e=document.querySelector('.atvwebplayersdk-toast-wrapper')||document.querySelector('.atvwebplayersdk-player-container');
 if(!e) return false;
 window.__sb3dMove=((window.__sb3dMove||0)+17)%200;
 ['pointermove','mousemove'].forEach(function(n){
  var C=n[0]==='p'?PointerEvent:MouseEvent;
  e.dispatchEvent(new C(n,{bubbles:true,composed:true,view:window,clientX:200+window.__sb3dMove,clientY:200,movementX:17,movementY:3,pointerType:'mouse'}));
 });
 return !!document.getElementById('atvwebplayersdk-settings-button');
})()
"""

    const val PRIME_SETTINGS = "atvwebplayersdk-settings-button"

    fun primeMenu(menu: PlayerMenu): String =
        when (menu) {
            PlayerMenu.SUBTITLES -> "atvwebplayersdk-subtitles-button"
            PlayerMenu.AUDIO -> "atvwebplayersdk-audio-button"
            PlayerMenu.SPEED -> "atvwebplayersdk-speed-button"
            PlayerMenu.QUALITY -> "atvwebplayersdk-video-quality-button"
        }

    fun clickId(id: String): String =
        "(function(){var b=document.getElementById('$id'); if(b)b.click(); return !!b;})()"

    /** One step back out of its settings. Returns true while a page of them is still open. */
    const val PRIME_CLOSE =
        """
(function(){
 var h=document.querySelector('#dv-web-player h2'); if(!h) return false;
 var p=h; while(p.parentElement&&p.id!=='dv-web-player'&&!p.querySelector('button')) p=p.parentElement;
 var bs=Array.prototype.slice.call(p.querySelectorAll('button'));
 var b=bs.filter(function(x){return /^(close|닫기)${'$'}/i.test(x.getAttribute('aria-label')||'');})[0]
  ||bs.filter(function(x){return !x.id&&!(x.innerText||'').trim();})[0]
  ||document.getElementById('atvwebplayersdk-settings-button');
 if(b) b.click();
 return true;
})()
"""

    private const val PRIME_FIND =
        """
 var h=document.querySelector('#dv-web-player h2'), p=h;
 while(p&&p.id!=='dv-web-player'&&!p.querySelector('input[type=radio],button[aria-pressed]')) p=p.parentElement;
 var items=[];
 if(p&&p.id!=='dv-web-player') p.querySelectorAll('input[type=radio],button[aria-pressed]').forEach(function(e){
  var box=e;
  if(e.tagName==='INPUT'){ box=e.closest('label')||e.parentElement; for(var i=0;i<3&&box&&!(box.innerText||'').trim();i++) box=box.parentElement; }
  var t=((box&&box.innerText)||'').split('\n').map(function(x){return x.trim();}).filter(Boolean);
  items.push({e:e,k:e.tagName+'|'+(e.value||'')+'|'+(t[0]||''),l:t[0]||'',d:t.slice(1).join(' '),
   s:e.tagName==='INPUT'?e.checked:e.getAttribute('aria-pressed')==='true'});
 });
"""

    /** The choices on the page of its settings that is open now. */
    const val PRIME_READ =
        "(function(){$PRIME_FIND return items.map(function(i){return {k:i.k,l:i.l,d:i.d,s:i.s};});})()"

    fun primePick(key: String): String =
        "(function(){$PRIME_FIND var k=${org.json.JSONObject.quote(key)}; var i=items.filter(function(x){return x.k===k;})[0]; if(i)i.e.click(); return !!i;})()"
}
