var START_PAGE = "\u003c!DOCTYPE html>\n\u003chtml lang=\"id\">\n\u003chead>\n\u003cmeta charset=\"utf-8\">\n\u003ctitle>RustBrowser\u003c/title>\n\u003cstyle>\n  body { font-family: Arial, sans-serif; margin: 0; background: #101623; color: #eef2f8; }\n  .kartu { max-width: 420px; margin: 56px auto; background: #1b2740; border: 1px solid #2d3d5f; border-radius: 16px; padding: 28px; text-align: center; }\n  h1 { margin: 0 0 8px; font-size: 24px; }\n  p { color: #a8bad4; line-height: 1.55; }\n  .angka { font-size: 56px; font-weight: 800; color: #ffb25e; margin: 14px 0; }\n  button { background: #f74c00; color: #fff; border: 0; border-radius: 9px; padding: 10px 18px; font-size: 15px; cursor: pointer; margin: 2px; }\n  button.kurang { background: #2d3d5f; }\n\u003c/style>\n\u003c/head>\n\u003cbody>\n  \u003cdiv class=\"kartu\">\n    \u003ch1>Halo dari RustBrowser!\u003c/h1>\n    \u003cp>Halaman ini dibuat oleh program RustBrowser di editor,\u003cbr>lalu ditampilkan di browser.\u003c/p>\n    \u003cdiv class=\"angka\" id=\"angka\">0\u003c/div>\n    \u003cbutton class=\"kurang\" onclick=\"ubah(-1)\">- Kurang\u003c/button>\n    \u003cbutton onclick=\"ubah(1)\">+ Tambah\u003c/button>\n    \u003cp>\u003csmall>Coba ubah teks &lt;h1&gt; di kode Rust, lalu Run lagi.\u003c/small>\u003c/p>\n  \u003c/div>\n  \u003cscript>\n    var n = 0;\n    function ubah(d) { n += d; document.getElementById('angka').textContent = n; }\n  \u003c/script>\n\u003c/body>\n\u003c/html>\n"; // diisi otomatis dari src/main.rs saat Run/Export
var START_OUTPUT = "\u003c!DOCTYPE html>\n\u003chtml lang=\"id\">\n\u003chead>\n\u003cmeta charset=\"utf-8\">\n\u003ctitle>Aplikasi Rust Maker\u003c/title>\n\u003cstyle>\n  body { font-family: Arial, sans-serif; margin: 0; background: #101623; color: #eef2f8; }\n  .kartu { max-width: 420px; margin: 56px auto; background: #1b2740; border: 1px solid #2d3d5f; border-radius: 16px; padding: 28px; text-align: center; }\n  h1 { margin: 0 0 8px; font-size: 24px; }\n  p { color: #a8bad4; line-height: 1.55; }\n  .angka { font-size: 56px; font-weight: 800; color: #ffb25e; margin: 14px 0; }\n  button { background: #f74c00; color: #fff; border: 0; border-radius: 9px; padding: 10px 18px; font-size: 15px; cursor: pointer; margin: 2px; }\n  button.kurang { background: #2d3d5f; }\n\u003c/style>\n\u003c/head>\n\u003cbody>\n  \u003cdiv class=\"kartu\">\n    \u003ch1>Halo dari Rust!\u003c/h1>\n    \u003cp>Halaman ini dibuat oleh program Rust di editor,\u003cbr>lalu ditampilkan di browser.\u003c/p>\n    \u003cdiv class=\"angka\" id=\"angka\">0\u003c/div>\n    \u003cbutton class=\"kurang\" onclick=\"ubah(-1)\">- Kurang\u003c/button>\n    \u003cbutton onclick=\"ubah(1)\">+ Tambah\u003c/button>\n    \u003cp>\u003csmall>Coba ubah teks &lt;h1&gt; di kode Rust, lalu Run lagi.\u003c/small>\u003c/p>\n  \u003c/div>\n  \u003cscript>\n    var n = 0;\n    function ubah(d) { n += d; document.getElementById('angka').textContent = n; }\n  \u003c/script>\n\u003c/body>\n\u003c/html>\n";
var SITE = "rustbrowser.app";
var NAV_SCRIPT = "<script>document.addEventListener('click',function(e){var a=e.target.closest?e.target.closest('a'):null;if(a){var h=a.getAttribute('href');if(h&&h.charAt(0)!=='#'){e.preventDefault();parent.postMessage({type:'rust-maker-nav',href:h},'*');}}});<\/script>";
var frame = document.getElementById('pageFrame');
var urlInput = document.getElementById('urlInput');
var overlayEl = document.getElementById('urlOverlay');
var downloads = [];
var HAS_HOST = !!(window.ipc && window.ipc.postMessage);
var externalActive = false;
var externalUrl = '';
var historyGlobal = [];
var tabSeq = 0, tabs = [], activeTabId = null;
function el(id){ return document.getElementById(id); }
function esc(s){ return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;'); }
var searchEngine = 'google';
var desktopMode = false;
var SEARCH_ENGINES = {
  google: 'https://www.google.com/search?q=',
  duckduckgo: 'https://duckduckgo.com/?q=',
  bing: 'https://www.bing.com/search?q='
};
var omniItems = [], omniSelected = -1;
function storageGet(k){
  try{ if(window.hostStore && window.hostStore.getItem) return window.hostStore.getItem(k); }catch(e){}
  try{ return localStorage.getItem(k); }catch(e){ return null; }
}
function storageSet(k, v){
  try{ if(window.hostStore && window.hostStore.setItem){ window.hostStore.setItem(k, v); return; } }catch(e){}
  try{ localStorage.setItem(k, v); }catch(e){}
}
function migrateInternal(u){ return String(u || '').replace(/^rust-maker\.app(?=\/|$)/, SITE); }
function saveUiState(){
  try{
    var data = {
      v: 2,
      bookmarks: bookmarks.map(function(b){ var u = typeof b === 'string' ? b : (b && b.url); if(!u) return null; return { url: migrateInternal(u), title: typeof b === 'string' ? migrateInternal(u) : String(b.title || migrateInternal(u)) }; }).filter(function(b){ return !!b; }),
      history: historyGlobal.map(migrateInternal),
      tabs: tabs.filter(function(t){ return !t.incognito; }).map(function(t){ return { id: t.id, url: migrateInternal(t.url), history: t.history.map(migrateInternal), hIndex: t.hIndex, title: t.title }; }),
      activeTabId: activeTabId,
      downloads: downloads.filter(function(d){ return d && d.hostPath; }).map(function(d){ return { name: d.name, time: d.time, hostPath: d.hostPath, failed: !!d.failed }; }),
      searchEngine: searchEngine,
      desktopMode: desktopMode
    };
    storageSet('rustbrowser-state-v2', JSON.stringify(data));
  }catch(e){}
}
function loadUiState(){
  try{
    var raw = storageGet('rustbrowser-state-v2') || storageGet('rustbrowser-state-v1');
    if(!raw) return false;
    var d = JSON.parse(raw);
    if(!d) return false;
    if(SEARCH_ENGINES[d.searchEngine]) searchEngine = d.searchEngine;
    desktopMode = d.desktopMode === true || storageGet('rustbrowser-desktop') === 'true';
    bookmarks = (Array.isArray(d.bookmarks) ? d.bookmarks : []).map(function(b){ if(typeof b === 'string') return { url: migrateInternal(b), title: migrateInternal(b) }; if(b && b.url) return { url: migrateInternal(b.url), title: String(b.title || migrateInternal(b.url)) }; return null; }).filter(function(b){ return !!b; });
    historyGlobal = Array.isArray(d.history) ? d.history.map(function(u){ return migrateInternal(u); }).slice(0, 100) : [];
    var savedDownloads = Array.isArray(d.downloads) ? d.downloads.filter(function(x){ return x && x.hostPath; }).map(function(x){ return { name: String(x.name || 'download'), blob: null, size: 0, time: String(x.time || ''), hostPath: String(x.hostPath), failed: !!x.failed, url: String(x.url || ''), status: x.failed ? 'failed' : 'done', progress: 100 }; }) : [];
    if(savedDownloads.length) downloads = savedDownloads.concat(downloads);
    if(Array.isArray(d.tabs) && d.tabs.length){
      var idMap = {}, restored = [];
      d.tabs.forEach(function(st){
        if(!st || !st.url) return;
        var hist = Array.isArray(st.history) && st.history.length ? st.history.map(function(u){ return migrateInternal(u); }) : [migrateInternal(st.url)];
        var hi = typeof st.hIndex === 'number' ? st.hIndex : hist.length - 1;
        hi = Math.max(0, Math.min(hi, hist.length - 1));
        var nt = { id: ++tabSeq, url: hist[hi], history: hist, hIndex: hi, title: String(st.title || 'Tab Baru'), favicon: null, nativeCanBack: false, nativeCanFwd: false, incognito: false };
        if(st.id != null) idMap[st.id] = nt.id;
        restored.push(nt);
      });
      if(restored.length){
        tabs = restored;
        activeTabId = idMap[d.activeTabId] != null ? idMap[d.activeTabId] : restored[restored.length - 1].id;
        return true;
      }
    }
    return false;
  }catch(e){ return false; }
}
function injectNav(html){
  if(!html || html.indexOf('rust-maker-nav') !== -1) return html;
  if(/<\/body>/i.test(html)) return html.replace(/<\/body>/i, NAV_SCRIPT + '</body>');
  return html + NAV_SCRIPT;
}
function searchUrl(q){
  var base = SEARCH_ENGINES[searchEngine] || SEARCH_ENGINES.google;
  return base.replace(/^https?:\/\//i,'') + encodeURIComponent(q);
}
function resolveUrl(input){
  var s = String(input || '').trim();
  if(!s) return SITE + '/';
  s = s.replace(/^https?:\/\//i,'').replace(/^www\./i,'');
  if(s === 'rust-maker.app' || s.indexOf('rust-maker.app/') === 0) return SITE + s.slice('rust-maker.app'.length) + (s === 'rust-maker.app' ? '/' : '');
  if(s.charAt(0) === '/') return SITE + s;
  if(s === 'output' || s === 'newtab' || s === 'bookmarks' || s === 'history' || s === 'settings') return SITE + '/' + s;
  if(!/\s/.test(s)){
    var first = s.split('/')[0].split('?')[0].split('#')[0];
    if(first.indexOf('.') !== -1 || first === 'localhost' || /^localhost:\d+$/.test(first) || /^\d{1,3}(\.\d{1,3}){3}(:\d+)?$/.test(first)) return s;
  }
  return searchUrl(s);
}
function parseUrl(url){
  var i = url.indexOf('/');
  if(i === -1) return { host: url, path: '/' };
  return { host: url.slice(0,i), path: url.slice(i) || '/' };
}
function pageTitle(html, fallback){
  var m = html && html.match(/<title[^>]*>([^<]+)<\/title>/i);
  return m ? m[1].trim() : fallback;
}
function outputDoc(){
  var body = START_OUTPUT || 'Belum ada output.';
  return '<!DOCTYPE html><html lang="id"><head><meta charset="utf-8"><title>Output — RustBrowser</title>' +
    '<style>body{font-family:ui-monospace,Consolas,monospace;background:#0d1117;color:#d6deeb;margin:0;padding:20px 22px;line-height:1.65}pre{white-space:pre-wrap;word-break:break-word;margin:0;font-size:13px}</style></head><body><pre>' + esc(body) + '</pre></body></html>';
}
function newTabDoc(){
  return '<!DOCTYPE html><html lang="id"><head><meta charset="utf-8"><title>Tab Baru</title>' +
    '<style>body{font-family:Arial,sans-serif;margin:0;background:#202124;color:#e8eaed;text-align:center;padding:64px 20px 30px}' +
    'form{max-width:560px;margin:0 auto}.cari{width:100%;box-sizing:border-box;background:#303134;border:none;border-radius:24px;padding:13px 20px;color:#e8eaed;font-size:15px;text-align:left;outline:none}' +
    '.tiles{display:flex;gap:14px;justify-content:center;margin-top:34px;flex-wrap:wrap}.tile{width:104px;text-decoration:none;color:#e8eaed;font-size:12px}.tile .ic{width:52px;height:52px;border-radius:50%;background:#f74c00;color:#fff;font-weight:900;font-size:23px;display:flex;align-items:center;justify-content:center;margin:0 auto 8px}.tile.out .ic{background:#35363a;font-size:19px}</style></head><body>' +
    '<h1 style="font-weight:500;font-size:30px;margin:0 0 22px">Tab Baru</h1>' +
    '<form onsubmit="parent.postMessage({type:\'rust-maker-nav\',href:this.q.value},\'*\');return false"><input name="q" class="cari" placeholder="Telusuri atau ketik URL \u2014 misalnya output" autocomplete="off"></form>' +
    '<div class="tiles">' +
    '<a class="tile" href="/"><span class="ic">R</span>RustBrowser</a>' +
    '<a class="tile out" href="/output"><span class="ic">&gt;_</span>Output Terakhir</a>' +
    '<a class="tile out" href="/bookmarks"><span class="ic">B</span>Bookmark</a>' +
    '<a class="tile out" href="/history"><span class="ic">H</span>Riwayat</a>' +
    '<a class="tile out" href="/settings"><span class="ic">S</span>Pengaturan</a>' +
    '</div></body></html>';
}
function fullUrlForInternal(u){
  return /^https?:\/\//i.test(u) ? u : 'https://' + u;
}
function encParam(u){ return encodeURIComponent(u).replace(/'/g, '%27'); }
function internalListDoc(title, inner){
  return '<!DOCTYPE html><html lang="id"><head><meta charset="utf-8"><title>' + esc(title) + '</title>' +
    '<style>body{font-family:Arial,sans-serif;margin:0;background:#202124;color:#e8eaed;padding:24px 18px 40px}' +
    'h1{font-size:22px;font-weight:500;margin:4px 0 18px}h2{font-size:13px;color:#9aa0a6;text-transform:uppercase;letter-spacing:.06em;margin:26px 0 8px}' +
    '.item{display:flex;gap:10px;align-items:center;background:#2b2c2f;border-radius:12px;padding:10px 12px;margin:0 0 8px}' +
    '.item .main{flex:1 1 auto;min-width:0}.item small{color:#9aa0a6;word-break:break-all}' +
    'a{color:#8ab4f8;text-decoration:none}button{background:#35363a;color:#e8eaed;border:1px solid #4a4d52;border-radius:16px;padding:8px 14px;font-size:12.5px;cursor:pointer}' +
    'button.active{background:#8ab4f8;color:#202124;border-color:#8ab4f8;font-weight:700}' +
    '.row{display:flex;gap:6px;flex-wrap:wrap}.row button{flex:1 1 auto}' +
    'p{color:#c9ced6;line-height:1.55}small{color:#9aa0a6}</style></head><body>' + inner + '</body></html>';
}
function bookmarksDoc(){
  var items = '';
  if(!bookmarks.length){
    items = '<p>Belum ada bookmark. Tambahkan dari menu \u22EE pada halaman web.</p>';
  } else {
    bookmarks.forEach(function(b){
      var u = typeof b === 'string' ? b : b.url;
      var ttl = typeof b === 'string' ? b : (b.title || b.url);
      items += '<div class="item"><div class="main"><a href="' + esc(fullUrlForInternal(u)) + '">' + esc(ttl) + '</a><br><small>' + esc(u) + '</small></div>' +
        '<button onclick="parent.postMessage({type:\'rust-maker-unbookmark\',href:decodeURIComponent(\'' + encParam(u) + '\')},\'*\')">Hapus</button></div>';
    });
  }
  return internalListDoc('Bookmark', '<h1>Bookmark</h1>' + items + '<p><a href="/">\u2190 Kembali ke Beranda</a></p>');
}
function historyDoc(){
  var items = '';
  items += '<p><button onclick="parent.postMessage({type:\'rust-maker-clear-history\'},\'*\')">Bersihkan semua riwayat</button></p>';
  if(!historyGlobal.length){
    items += '<p>Belum ada riwayat.</p>';
  } else {
    historyGlobal.forEach(function(u){
      items += '<div class="item"><div class="main"><a href="' + esc(fullUrlForInternal(u)) + '">' + esc(u) + '</a></div>' +
        '<button onclick="parent.postMessage({type:\'rust-maker-history-remove\',href:decodeURIComponent(\'' + encParam(u) + '\')},\'*\')">Hapus</button></div>';
    });
  }
  return internalListDoc('Riwayat', '<h1>Riwayat</h1>' + items + '<p><a href="/">\u2190 Kembali ke Beranda</a></p>');
}
function settingsDoc(){
  var adblockOn = storageGet('rustbrowser-adblock-js') !== 'false';
  var darkOn = storageGet('rustbrowser-darkening-js') === 'true';
  var themePref = storageGet('rustbrowser-theme') || 'auto';
  var zoomNow = parseInt(storageGet('rustbrowser-textzoom-js') || '100', 10) || 100;
  function btn(active, type, val, label){
    return '<button' + (active ? ' class="active"' : '') + ' onclick="parent.postMessage({type:\'' + type + '\',value:' + val + '},\'*\')">' + label + '</button>';
  }
  function onOff(v){ return v ? 'Aktif' : 'Nonaktif'; }
  var inner = '<h1>Pengaturan</h1>';
  inner += '<h2>Mesin telusur omnibox</h2><div class="row">' +
    btn(searchEngine === 'google', 'rust-maker-set-engine', "'google'", 'Google') +
    btn(searchEngine === 'duckduckgo', 'rust-maker-set-engine', "'duckduckgo'", 'DuckDuckGo') +
    btn(searchEngine === 'bing', 'rust-maker-set-engine', "'bing'", 'Bing') + '</div>';
  inner += '<h2>Tema tampilan</h2><div class="row">' +
    btn(themePref === 'auto', 'rust-maker-set-theme', "'auto'", 'Otomatis') +
    btn(themePref === 'light', 'rust-maker-set-theme', "'light'", 'Terang') +
    btn(themePref === 'dark', 'rust-maker-set-theme', "'dark'", 'Gelap') + '</div>';
  inner += '<h2>Halaman eksternal</h2><div class="row">' +
    btn(false, 'rust-maker-set-desktop', desktopMode ? 'false' : 'true', 'Mode desktop: ' + onOff(desktopMode)) +
    btn(adblockOn, 'rust-maker-set-adblock', adblockOn ? 'false' : 'true', 'Pemblokir iklan: ' + onOff(adblockOn)) +
    btn(darkOn, 'rust-maker-set-darkening', darkOn ? 'false' : 'true', 'Mode gelap halaman: ' + onOff(darkOn)) + '</div>';
  inner += '<h2>Zoom teks halaman</h2><div class="row">' +
    btn(zoomNow === 80, 'rust-maker-set-textzoom', '80', '80%') +
    btn(zoomNow === 100, 'rust-maker-set-textzoom', '100', '100%') +
    btn(zoomNow === 120, 'rust-maker-set-textzoom', '120', '120%') +
    btn(zoomNow === 150, 'rust-maker-set-textzoom', '150', '150%') + '</div>';
  inner += '<h2>Data situs</h2><div class="row">' +
    btn(false, 'rust-maker-clear-data', "'cookies'", 'Bersihkan cookie') +
    btn(false, 'rust-maker-clear-data', "'cache'", 'Bersihkan cache') +
    btn(false, 'rust-maker-clear-data', "'storage'", 'Penyimpanan situs') +
    btn(false, 'rust-maker-clear-data', "'history'", 'Riwayat & bookmark') + '</div>';
  inner += '<h2>Browser default</h2><p>Jadikan RustBrowser sebagai browser default agar tautan dari aplikasi lain terbuka di sini.</p>' +
    '<div class="row">' + btn(false, 'rust-maker-default-browser', 'true', 'Jadikan browser default') + '</div>';
  inner += '<p><small>RustBrowser 1.2.0 \u2022 Android WebView. Tab samaran tidak disimpan; cookie/cache-nya berbagi profil aplikasi.</small></p>';
  inner += '<p><a href="/">\u2190 Kembali ke Beranda</a></p>';
  return internalListDoc('Pengaturan', inner);
}
function errorDoc(url, code, msg){
  return '<!DOCTYPE html><html lang="id"><head><meta charset="utf-8"><title>' + esc(url) + '</title>' +
    '<style>body{font-family:Arial,sans-serif;margin:0;background:#fff;color:#202124}.wrap{max-width:520px;margin:70px auto;padding:0 24px}.wrap h1{font-size:23px;font-weight:500}.wrap p{color:#5f6368;line-height:1.6}.kode{color:#80868b;font-size:12px;letter-spacing:.6px}button{background:#1a73e8;color:#fff;border:0;border-radius:8px;padding:9px 18px;font-size:14px;cursor:pointer;margin-top:10px}</style></head><body>' +
    '<div class="wrap"><h1>Situs ini tidak dapat dijangkau</h1><p>' + msg + '</p><p class="kode">' + esc(code) + '</p>' +
    '<button onclick="parent.postMessage({type:\'rust-maker-back\'},\'*\')">Kembali</button></div></body></html>';
}
var suppressTabClick = false;
var bookmarks = [];
var lastWinW = window.innerWidth || 1280;
var lastWinH = window.innerHeight || 800;
window.addEventListener('resize', function(){
  if(!externalActive){ lastWinW = window.innerWidth; lastWinH = window.innerHeight; }
  refreshShellForOpenPanels();
});
function winSizeForHost(){
  // Saat eksternal aktif shell dikecilkan host setinggi toolbar, jadi
  // innerHeight bukan tinggi jendela penuh — pakai cache ukuran terakhir saat penuh.
  if(externalActive) return [Math.max(window.innerWidth || 0, lastWinW), Math.max(window.innerHeight || 0, lastWinH)];
  lastWinW = window.innerWidth; lastWinH = window.innerHeight;
  return [lastWinW, lastWinH];
}
// Saat situs eksternal aktif, host menyusutkan WebView shell setinggi
// toolbarWrap. Panel yang menjorok ke bawah toolbar (menu titik tiga,
// panel unduhan, overlay omnibox) berada di luar bounds shell sehingga
// terpotong dan tidak terlihat. Karena itu shell diperluas sementara
// sampai bawah panel, lalu dikembalikan setinggi toolbar saat panel
// ditutup. Konten eksternal tidak dimuat ulang oleh perubahan ini.
var lastShellTopSent = 0;
function toolbarBottomCss(){
  var tb = el('toolbarWrap');
  return tb ? tb.getBoundingClientRect().bottom : 0;
}
function hostSetShellTop(cssTop){
  if(!externalActive) return;
  var top = Math.ceil(cssTop);
  if(!top || Math.abs(top - lastShellTopSent) < 2) return;
  lastShellTopSent = top;
  try{ if(window.ipc && window.ipc.postMessage) window.ipc.postMessage('rust-maker-shell:' + top); }catch(e){}
}
function expandShellForPanel(panel){
  if(!panel || !externalActive) return;
  // Diukur sinkron: membaca rect langsung memaksa reflow, jadi panel yang
  // baru ditampilkan tetap terukur benar tanpa menunggu frame animasi.
  try{
    if(panel.hidden) return;
    if(panel.id === 'menuPanel'){
      var avail = winSizeForHost()[1] - toolbarBottomCss() - 10;
      panel.style.maxHeight = Math.max(140, Math.min(520, avail)) + 'px';
    }
    var bottom = panel.getBoundingClientRect().bottom;
    var top = Math.ceil(Math.min(bottom + 12, winSizeForHost()[1]));
    if(top > toolbarBottomCss()) hostSetShellTop(top);
  }catch(e){}
}
function restoreShellToToolbar(){
  if(!externalActive) return;
  var mp = el('menuPanel');
  if(mp && !mp.hidden){ expandShellForPanel(mp); return; }
  hostSetShellTop(toolbarBottomCss());
}
function refreshShellForOpenPanels(){
  if(!externalActive) return;
  var mp = el('menuPanel'), dp = el('dlPanel');
  if(mp && !mp.hidden) expandShellForPanel(mp);
  else if(dp && !dp.hidden) expandShellForPanel(dp);
  else if(overlayEl && !overlayEl.hidden) expandShellForPanel(overlayEl);
  else restoreShellToToolbar();
}
var loadTimer = null;
var loadListenerBound = false;
function startLoadProgress(){
  var bar = el('loadBar');
  if(bar) bar.classList.add('on');
  if(!loadListenerBound){
    loadListenerBound = true;
    frame.addEventListener('load', function(){ stopLoadProgress(); });
  }
  if(loadTimer) clearTimeout(loadTimer);
  loadTimer = setTimeout(function(){ stopLoadProgress(); }, 1800);
}
function stopLoadProgress(){
  var bar = el('loadBar');
  if(bar) bar.classList.remove('on');
  if(loadTimer){ clearTimeout(loadTimer); loadTimer = null; }
}
function toggleBookmark(){
  var t = activeTab();
  if(!t) return;
  var idx = -1;
  bookmarks.forEach(function(b, i){ if((typeof b === 'string' ? b : b.url) === t.url) idx = i; });
  if(idx === -1) bookmarks.push({ url: t.url, title: t.title || t.url });
  else bookmarks.splice(idx, 1);
  saveUiState();
  updateMenuNavState();
}
var bookmarkBtnEl = el('menuBookmark');
if(bookmarkBtnEl) bookmarkBtnEl.addEventListener('click', function(){
  toggleBookmark();
  closeMenu();
});
var expectHostNav = null;
function __hostNav(tabId, rawUrl, canBack, canFwd){
  var t = (tabId != null ? findTabById(tabId) : null) || activeTab();
  if(!t) return;
  if(canBack !== undefined) t.nativeCanBack = !!canBack;
  if(canFwd !== undefined) t.nativeCanFwd = !!canFwd;
  if(!rawUrl || rawUrl.indexOf('http') !== 0) return;
  var norm = resolveUrl(rawUrl);
  if(/\/$/.test(norm) && norm.split('/').length === 2) norm = norm.slice(0, -1);
  var canonUrl = function(u){ return String(u || '').replace(/\/$/, ''); };
  var isActiveTab = (t.id === activeTabId);
  if(canonUrl(norm) === canonUrl(t.history[t.hIndex])){
    t.url = norm;
    if(isActiveTab){
      if(document.activeElement !== urlInput) urlInput.value = t.url;
      updateMenuNavState();
    }
    return;
  }
  if(isActiveTab){
    if(expectHostNav === 'back' && t.hIndex > 0 && canonUrl(norm) === canonUrl(t.history[t.hIndex-1])){
      t.hIndex--; t.url = norm;
    } else if(expectHostNav === 'forward' && t.hIndex < t.history.length-1 && canonUrl(norm) === canonUrl(t.history[t.hIndex+1])){
      t.hIndex++; t.url = norm;
    } else if(pendingPushUrl && canonUrl(t.history[t.hIndex]) === canonUrl(pendingPushUrl)){
      // Redirect dari URL yang baru saja di-navigate: ganti entri teratas,
      // jangan tumpuk entri redirect di atas URL asal.
      t.history[t.hIndex] = norm; t.url = norm;
    } else {
      t.history = t.history.slice(0, t.hIndex+1);
      t.history.push(norm); t.hIndex++; t.url = norm;
      trimTabHistory(t);
    }
    expectHostNav = null;
    clearPendingPush();
    if(document.activeElement !== urlInput) urlInput.value = t.url;
    var oi = el('omniIcon');
    if(oi) oi.innerHTML = parseUrl(t.url).host !== SITE
      ? '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><rect x="4" y="10" width="16" height="10" rx="2"></rect><path d="M8 10V7a4 4 0 0 1 8 0v3"></path></svg>'
      : '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="11" cy="11" r="7"></circle><path d="M20 20l-3.8-3.8"></path></svg>';
    updateMenuNavState();
    renderTabs();
  } else {
    t.url = norm;
  }
}
function __hostTitle(tabId, title){
  var t = (tabId != null ? findTabById(tabId) : null) || activeTab();
  if(!t || !title) return;
  if(t.title !== title){
    t.title = String(title);
    bookmarks.forEach(function(b){ if(typeof b !== 'string' && b.url === t.url) b.title = t.title; });
    renderTabs();
    saveUiState();
  }
}
function __hostFavicon(tabId, dataUrl){
  var t = (tabId != null ? findTabById(tabId) : null);
  if(!t || !dataUrl) return;
  if(t.favicon !== dataUrl){ t.favicon = dataUrl; renderTabs(); }
}
function __hostLoading(tabId, loading){
  if(tabId != null && tabId !== activeTabId) return;
  isLoadingActive = !!loading;
  var rb = el('reloadBtn');
  if(rb){
    rb.classList.toggle('spinning', isLoadingActive);
    rb.title = isLoadingActive ? 'Berhenti memuat' : 'Muat ulang';
    rb.setAttribute('aria-label', rb.title);
  }
  if(isLoadingActive) startLoadProgress();
  else stopLoadProgress();
  if(rb) rb.classList.toggle('spinning', isLoadingActive);
}
function __hostOpenUrl(url){
  if(url) navigate(String(url));
}
function __hostDownloadStart(url, name){
  if(!url) return;
  var existing = null;
  downloads.forEach(function(d){ if(d.url === url && !existing) existing = d; });
  if(existing && existing.status === 'downloading') return;
  if(existing && (existing.failed || existing.status === 'cancelled')){
    existing.name = name || existing.name;
    existing.status = 'downloading'; existing.failed = false;
    existing.hostPath = ''; existing.progress = 0; existing.time = new Date().toLocaleTimeString('id-ID', {hour:'2-digit', minute:'2-digit'});
  } else {
    downloads.unshift({ name: name || 'download', url: url, blob: null, size: 0, time: new Date().toLocaleTimeString('id-ID', {hour:'2-digit', minute:'2-digit'}), hostPath: '', failed: false, status: 'downloading', progress: 0 });
  }
  renderDownloads(); saveUiState();
}
function __hostDownloadProgress(url, percent, done, total){
  var found = null;
  downloads.forEach(function(d){ if(d.url === url && d.status === 'downloading') found = d; });
  if(!found) return;
  found.progress = percent; found.doneBytes = done; found.totalBytes = total;
  if(!el('dlPanel').hidden) renderDownloads();
}
function __hostDownloadRemoved(path){
  downloads = downloads.filter(function(d){ return d.hostPath !== path; });
  renderDownloads(); saveUiState();
}
function __hostDownload(url, path, ok){
  var found = null;
  downloads.forEach(function(d){ if(d.url === url && d.status === 'downloading' && !found) found = d; });
  if(found){
    found.hostPath = path || '';
    found.failed = !ok;
    found.status = ok ? 'done' : 'failed';
    found.progress = ok ? 100 : found.progress;
    renderDownloads(); saveUiState(); return;
  }
  var name = String(path || url || 'download').split('/').pop().split(String.fromCharCode(92)).pop();
  if(!name) name = 'download';
  downloads.unshift({ name:name, url:url, blob:null, size:0, time:new Date().toLocaleTimeString('id-ID', {hour:'2-digit', minute:'2-digit'}), hostPath:path || '', failed:!ok, status: ok ? 'done' : 'failed', progress: ok ? 100 : 0 });
  renderDownloads();
  saveUiState();
}
function setExtClass(on){
  try{
    document.documentElement.classList.toggle('ext', !!on);
    if(document.body) document.body.classList.toggle('ext', !!on);
  }catch(e){}
}
function setFrame(url, tabId){
  startLoadProgress();
  var p = parseUrl(url);
  if(p.host !== SITE){
    if(HAS_HOST){
      frame.removeAttribute('src');
      frame.removeAttribute('srcdoc');
      externalActive = true;
      setExtClass(true);
      externalUrl = url;
      var top = el('toolbarWrap').getBoundingClientRect().bottom;
      var sz = winSizeForHost();
      window.ipc.postMessage('rust-maker-load:' + (tabId != null ? tabId : 0) + '|' + url + '|' + top + '|' + sz[0] + '|' + sz[1]);
      lastShellTopSent = Math.ceil(top);
    } else {
      frame.removeAttribute('srcdoc');
      frame.src = 'https://' + url;
    }
    return p.host;
  }
  if(externalActive && HAS_HOST){
    var top2 = el('toolbarWrap').getBoundingClientRect().bottom;
    var sz2 = winSizeForHost();
    externalActive = false;
    window.ipc.postMessage('rust-maker-hide:' + top2 + '|' + sz2[0] + '|' + sz2[1]);
    lastShellTopSent = 0;
  }
  setExtClass(false);
  frame.removeAttribute('src');
  if(p.path === '/' || p.path === ''){
    frame.srcdoc = injectNav(START_PAGE || outputDoc());
    return pageTitle(START_PAGE, 'RustBrowser');
  }
  if(p.path === '/output'){ frame.srcdoc = injectNav(outputDoc()); return 'Output — RustBrowser'; }
  if(p.path === '/newtab'){ frame.srcdoc = injectNav(newTabDoc()); return 'Tab Baru'; }
  if(p.path === '/bookmarks'){ frame.srcdoc = injectNav(bookmarksDoc()); return 'Bookmark'; }
  if(p.path === '/history'){ frame.srcdoc = injectNav(historyDoc()); return 'Riwayat'; }
  if(p.path === '/settings'){ frame.srcdoc = injectNav(settingsDoc()); return 'Pengaturan'; }
  frame.srcdoc = injectNav(errorDoc(url, 'ERR_NOT_FOUND_404', 'Halaman <b>' + esc(p.path) + '</b> tidak ada di situs ini.'));
  return url;
}

function newTab(url, incognito){
  var startUrl = url || (SITE + '/newtab');
  var t = { id: ++tabSeq, url: startUrl, history: [startUrl], hIndex: 0, title: 'Tab Baru', favicon: null, nativeCanBack: false, nativeCanFwd: false, incognito: !!incognito };
  tabs.push(t); activeTabId = t.id;
  return t;
}
function activeTab(){ for(var i=0;i<tabs.length;i++) if(tabs[i].id === activeTabId) return tabs[i]; return tabs[0]; }
function renderTabs(){
  var strip = el('tabStrip');
  strip.innerHTML = '';
  var drag = null;
  function tabPointerDown(e){
    if(e.target.closest && e.target.closest('.tClose')) return;
    if(e.button !== undefined && e.button > 0) return;
    var b = e.currentTarget;
    drag = { el:b, id:parseInt(b.dataset.tabId, 10), startX:e.clientX, startY:e.clientY, active:false, fromIndex:-1, targetIndex:-1, rects:null, width:0, lastDx:0 };
    try{ b.setPointerCapture(e.pointerId); }catch(_){}
  }
  function tabPointerMove(e){
    if(!drag || drag.el !== e.currentTarget) return;
    var b = drag.el;
    if(!drag.active){
      var adx = e.clientX - drag.startX;
      if(Math.abs(adx) < 5 || Math.abs(adx) <= Math.abs(e.clientY - drag.startY)) return;
      drag.active = true;
      drag.fromIndex = -1;
      for(var i=0;i<tabs.length;i++) if(tabs[i].id === drag.id) drag.fromIndex = i;
      if(drag.fromIndex < 0){ drag = null; return; }
      drag.targetIndex = drag.fromIndex;
      drag.rects = [];
      var els = strip.querySelectorAll('.tab');
      for(var j=0;j<els.length;j++) drag.rects.push(els[j].getBoundingClientRect());
      drag.width = b.offsetWidth + 2;
      b.classList.add('dragging');
    }
    e.preventDefault();
    var dx = e.clientX - drag.startX;
    drag.lastDx = dx;
    b.style.transform = 'translateX(' + dx + 'px) scale(.98)';
    var r0 = drag.rects[drag.fromIndex];
    var center = r0.left + r0.width/2 + dx;
    var target = drag.fromIndex;
    for(var k=0;k<drag.rects.length;k++){
      if(k === drag.fromIndex) continue;
      var mid = drag.rects[k].left + drag.rects[k].width/2;
      if(drag.fromIndex < k && center > mid) target = k;
      else if(drag.fromIndex > k && center < mid) target = k;
    }
    drag.targetIndex = target;
    var els2 = strip.querySelectorAll('.tab');
    for(var m=0;m<els2.length;m++){
      var elx = els2[m];
      if(elx === b) continue;
      var shift = 0;
      if(drag.fromIndex < target && m > drag.fromIndex && m <= target) shift = -drag.width;
      else if(drag.fromIndex > target && m < drag.fromIndex && m >= target) shift = drag.width;
      elx.style.transform = shift ? 'translateX(' + shift + 'px)' : '';
    }
  }
  function tabPointerUp(e){
    if(!drag || drag.el !== e.currentTarget) return;
    var b = drag.el;
    try{ b.releasePointerCapture(e.pointerId); }catch(_){}
    if(!drag.active){ drag = null; return; }
    var fromIndex = drag.fromIndex, targetIndex = drag.targetIndex, lastDx = drag.lastDx;
    var startLeft = drag.rects[fromIndex].left + lastDx;
    drag = null;
    suppressTabClick = true;
    setTimeout(function(){ suppressTabClick = false; }, 80);
    if(targetIndex !== fromIndex){
      var item = tabs.splice(fromIndex, 1)[0];
      tabs.splice(targetIndex, 0, item);
    }
    renderTabs();
    var moved = strip.querySelectorAll('.tab')[targetIndex];
    if(moved){
      moved.classList.remove('entering');
      var finalLeft = moved.getBoundingClientRect().left;
      var delta = startLeft - finalLeft;
      moved.style.transition = 'none';
      moved.style.transform = 'translateX(' + delta + 'px) scale(.98)';
      void moved.offsetWidth;
      requestAnimationFrame(function(){
        moved.style.transition = 'transform .18s ease';
        moved.style.transform = '';
        setTimeout(function(){ moved.style.transition = ''; }, 220);
      });
    }
  }
  function tabPointerCancel(e){
    if(!drag || drag.el !== e.currentTarget) return;
    var els = strip.querySelectorAll('.tab');
    for(var i=0;i<els.length;i++){ els[i].style.transform = ''; els[i].classList.remove('dragging'); }
    drag = null;
  }
  tabs.forEach(function(t){
    var b = document.createElement('button');
    b.className = 'tab' + (t.id === activeTabId ? ' active' : '') + (t.id === tabSeq ? ' entering' : '');
    b.title = t.title;
    b.dataset.tabId = t.id;
    var p = parseUrl(t.url);
    if(p.host !== SITE){
      var img = document.createElement('img');
      img.className = 'favImg';
      img.alt = '';
      img.src = t.favicon || ((t.url.indexOf('http://') === 0 ? 'http://' : 'https://') + p.host + '/favicon.ico');
      img.onerror = function(){
        var s = document.createElement('span');
        s.className = 'fav';
        s.textContent = (p.host.charAt(0) || 'R').toUpperCase();
        if(img.parentNode) img.parentNode.replaceChild(s, img);
      };
      b.appendChild(img);
    } else {
      var fav = document.createElement('span');
      fav.className = 'fav';
      fav.textContent = 'R';
      b.appendChild(fav);
    }
    var ttl = document.createElement('span'); ttl.className = 'tTitle'; ttl.textContent = t.incognito ? ('Samaran \u2014 ' + t.title) : t.title;
    var cls = document.createElement('span'); cls.className = 'tClose'; cls.textContent = '×'; cls.title = 'Tutup tab';
    cls.addEventListener('click', function(e){ e.stopPropagation(); closeTab(t.id); });
    b.appendChild(ttl); b.appendChild(cls);
    b.addEventListener('pointerdown', tabPointerDown);
    b.addEventListener('pointermove', tabPointerMove);
    b.addEventListener('pointerup', tabPointerUp);
    b.addEventListener('pointercancel', tabPointerCancel);
    b.addEventListener('click', function(){ if(suppressTabClick) return; activeTabId = t.id; renderActive(); });
    strip.appendChild(b);
  });
  var plus = document.createElement('button');
  plus.className = 'newTabBtn'; plus.textContent = '+'; plus.title = 'Tab baru';
  plus.addEventListener('click', function(){ newTab(); renderActive(); urlInput.focus(); urlInput.select(); });
  strip.appendChild(plus);
  saveUiState();
}

var closedTabs = [];
var isLoadingActive = false;
var pendingPushUrl = null;
var pendingPushTimer = null;
var expectTimer = null;
function setPendingPush(u){
  pendingPushUrl = u;
  if(pendingPushTimer) clearTimeout(pendingPushTimer);
  pendingPushTimer = setTimeout(function(){ pendingPushUrl = null; pendingPushTimer = null; }, 5000);
}
function clearPendingPush(){
  pendingPushUrl = null;
  if(pendingPushTimer){ clearTimeout(pendingPushTimer); pendingPushTimer = null; }
}
function setExpectHostNav(v){
  expectHostNav = v;
  if(expectTimer) clearTimeout(expectTimer);
  if(v){ expectTimer = setTimeout(function(){ expectHostNav = null; expectTimer = null; }, 3000); }
}
function trimTabHistory(t){
  while(t.history.length > 50){ t.history.shift(); if(t.hIndex > 0) t.hIndex--; }
}
function findTabById(id){
  for(var i = 0; i < tabs.length; i++) if(tabs[i].id === id) return tabs[i];
  return null;
}
function closeTab(id){
  var idx = -1;
  for(var i=0;i<tabs.length;i++) if(tabs[i].id === id){ idx = i; break; }
  if(idx === -1) return;
  function removeTab(){
    var closingTab = tabs[idx];
    if(closingTab){
      closedTabs.push({ url: closingTab.url, history: closingTab.history.slice(), hIndex: closingTab.hIndex, title: closingTab.title, incognito: !!closingTab.incognito, favicon: closingTab.favicon || null });
      if(closedTabs.length > 5) closedTabs.shift();
    }
    tabs.splice(idx, 1);
    if(HAS_HOST){ try{ window.ipc.postMessage('rust-maker-close-tab:' + id); }catch(e){} }
    if(tabs.length === 0) newTab();
    else if(activeTabId === id) activeTabId = tabs[Math.min(idx, tabs.length-1)].id;
    renderActive();
  }
  var tabEl = el('tabStrip') ? el('tabStrip').children[idx] : null;
  if(tabEl){
    tabEl.classList.add('closing');
    setTimeout(removeTab, 150);
  } else {
    removeTab();
  }
}

function renderTabList(){
  var list = el('tabList');
  if(!list) return;
  list.innerHTML = '';
  var q = '';
  var inp = el('tabSearchInput');
  if(inp) q = inp.value.trim().toLowerCase();
  var shown = 0;
  tabs.forEach(function(t){
    if(q && (t.title + ' ' + t.url).toLowerCase().indexOf(q) === -1) return;
    shown++;
    var row = document.createElement('div'); row.className = 'dlItem';
    var info = document.createElement('div'); info.className = 'tabRowInfo';
    var nm = document.createElement('div'); nm.className = 'dlName';
    nm.textContent = (t.incognito ? 'Samaran \u2014 ' : '') + t.title;
    var mt = document.createElement('div'); mt.className = 'dlMeta'; mt.textContent = t.url;
    info.appendChild(nm); info.appendChild(mt);
    info.addEventListener('click', function(){
      activeTabId = t.id;
      el('tabPanel').hidden = true;
      restoreShellToToolbar();
      renderActive();
    });
    var cls = document.createElement('button');
    cls.className = 'dlBtn ghost'; cls.textContent = '\u00d7'; cls.title = 'Tutup tab';
    cls.setAttribute('aria-label', 'Tutup tab');
    cls.addEventListener('click', function(ev){
      ev.stopPropagation();
      closeTab(t.id);
      setTimeout(renderTabList, 200);
    });
    row.appendChild(info); row.appendChild(cls); list.appendChild(row);
  });
  if(!shown){
    var d = document.createElement('div');
    d.className = 'dlEmpty';
    d.textContent = 'Tidak ada tab yang cocok.';
    list.appendChild(d);
  }
}
function toggleTabPanel(){
  var p = el('tabPanel');
  if(!p) return;
  p.hidden = !p.hidden;
  if(!p.hidden){
    renderTabList();
    expandShellForPanel(p);
    var inp2 = el('tabSearchInput');
    if(inp2) inp2.focus();
  } else restoreShellToToolbar();
}
function nextTab(dir){
  if(tabs.length < 2) return;
  var idx = 0;
  tabs.forEach(function(t, i){ if(t.id === activeTabId) idx = i; });
  idx = (idx + (dir < 0 ? -1 : 1) + tabs.length) % tabs.length;
  activeTabId = tabs[idx].id;
  renderActive();
}
function duplicateTab(){
  var src = activeTab();
  if(!src) return;
  var t = { id: ++tabSeq, url: src.url, history: src.history.slice(), hIndex: src.hIndex, title: src.title, favicon: src.favicon || null, nativeCanBack: false, nativeCanFwd: false, incognito: !!src.incognito };
  tabs.push(t); activeTabId = t.id; renderActive();
}
function reopenClosedTab(){
  var c = closedTabs.pop();
  if(!c) return false;
  var hist = (c.history && c.history.length) ? c.history.slice() : [c.url];
  var hi = (typeof c.hIndex === 'number') ? c.hIndex : hist.length - 1;
  if(hi >= hist.length) hi = hist.length - 1;
  if(hi < 0) hi = 0;
  var t = { id: ++tabSeq, url: c.url, history: hist, hIndex: hi, title: c.title || 'Tab Baru', favicon: c.favicon || null, nativeCanBack: false, nativeCanFwd: false, incognito: !!c.incognito };
  tabs.push(t); activeTabId = t.id; renderActive();
  return true;
}
function renderActive(){
  var t = activeTab();
  if(!t) return;
  var frameTitle = setFrame(t.url, t.id);
  var hostNameNow = parseUrl(t.url).host;
  if(hostNameNow === SITE || !t.title || t.title === 'Tab Baru' || t.title === hostNameNow) t.title = frameTitle;
  if(document.activeElement !== urlInput) urlInput.value = t.url;
  var pp = parseUrl(t.url);
  var oi = el('omniIcon');
  if(oi) oi.innerHTML = pp.host !== SITE
    ? '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><rect x="4" y="10" width="16" height="10" rx="2"></rect><path d="M8 10V7a4 4 0 0 1 8 0v3"></path></svg>'
    : '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="11" cy="11" r="7"></circle><path d="M20 20l-3.8-3.8"></path></svg>';
  updateMenuNavState();
  historyGlobal = [t.url].concat(historyGlobal.filter(function(u){ return u !== t.url; })).slice(0, 100);
  renderTabs();
}

function navigate(url, push){
  var t = activeTab();
  if(!t) return;
  var target = resolveUrl(url);
  if(push !== false){
    t.history = t.history.slice(0, t.hIndex + 1);
    if(t.history[t.hIndex] !== target){ t.history.push(target); t.hIndex++; trimTabHistory(t); if(parseUrl(target).host !== SITE) setPendingPush(target); }
  }
  t.url = target;
  overlayEl.hidden = true;
  restoreShellToToolbar();
  renderActive();
}
function canGoBackJs(t){
  return !!t && (t.hIndex > 0 || !!t.nativeCanBack);
}
function canGoForwardJs(t){
  return !!t && (t.hIndex < t.history.length - 1 || !!t.nativeCanFwd);
}
function goBack(){
  var t = activeTab();
  if(!t) return;
  var prev = (t.hIndex > 0) ? parseUrl(t.history[t.hIndex-1]) : null;
  if(externalActive && HAS_HOST && t.nativeCanBack && (!prev || prev.host !== SITE)){
    setExpectHostNav('back');
    window.ipc.postMessage('rust-maker-back');
    return;
  }
  if(t.hIndex <= 0) return;
  if(externalActive && HAS_HOST && prev && prev.host !== SITE){
    setExpectHostNav('back');
    window.ipc.postMessage('rust-maker-back');
    return;
  }
  t.hIndex--; t.url = t.history[t.hIndex]; renderActive();
}
function goForward(){
  var t = activeTab();
  if(!t) return;
  var next = (t.hIndex < t.history.length - 1) ? parseUrl(t.history[t.hIndex+1]) : null;
  if(externalActive && HAS_HOST && t.nativeCanFwd && (!next || next.host !== SITE)){
    setExpectHostNav('forward');
    window.ipc.postMessage('rust-maker-forward');
    return;
  }
  if(t.hIndex >= t.history.length - 1) return;
  if(externalActive && HAS_HOST && next && next.host !== SITE){
    setExpectHostNav('forward');
    window.ipc.postMessage('rust-maker-forward');
    return;
  }
  t.hIndex++; t.url = t.history[t.hIndex]; renderActive();
}

function reloadPage(){
  var t = activeTab();
  if(!t) return;
  var p = parseUrl(t.url);
  startLoadProgress();
  if(p.host !== SITE){
    if(externalActive && HAS_HOST){ window.ipc.postMessage('rust-maker-reload'); return; }
    var src = 'https://' + t.url;
    if(frame.getAttribute('src') === src){
      frame.src = 'about:blank';
      setTimeout(function(){ frame.src = src; }, 30);
    } else {
      frame.src = src;
    }
  } else renderActive();
}

function omniItem(label, sub, tag, url, index){
  var d = document.createElement('div');
  d.className = 'omniItem' + (index === omniSelected ? ' selected' : '');
  d.dataset.omniIndex = index;
  d.innerHTML = '<span class="omniIcon"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="12" cy="12" r="8.5"></circle><path d="M3.5 12h17M12 3.5c2.5 2.3 3.8 5.1 3.8 8.5S14.5 17.2 12 20.5c-2.5-2.3-3.8-5.1-3.8-8.5S9.5 5.8 12 3.5z"></path></svg></span>' +
    '<span class="omniMain"><span class="omniLabel"></span><br><span class="omniSub"></span></span>' +
    (tag ? '<span class="omniTag"></span>' : '');
  d.querySelector('.omniLabel').textContent = label;
  d.querySelector('.omniSub').textContent = sub;
  if(tag) d.querySelector('.omniTag').textContent = tag;
  d.addEventListener('mousedown', function(e){ e.preventDefault(); navigate(url); urlInput.blur(); });
  return d;
}
function highlightOmni(){
  var items = overlayEl.querySelectorAll('.omniItem');
  for(var i = 0; i < items.length; i++) items[i].classList.toggle('selected', i === omniSelected);
  if(omniSelected >= 0 && items[omniSelected]) items[omniSelected].scrollIntoView({ block: 'nearest' });
}
function renderOverlay(){
  var typed = urlInput.value.trim();
  var q = typed.toLowerCase();
  overlayEl.innerHTML = '';
  omniItems = []; omniSelected = -1;
  var items = [];
  if(typed) items.push({ label: 'Buka ' + typed, sub: resolveUrl(typed), tag: '', url: resolveUrl(typed) });
  bookmarks.forEach(function(b){ var u = typeof b === 'string' ? b : b.url; if(!u) return; var ttl = typeof b === 'string' ? b : (b.title || b.url); items.push({ label: ttl, sub: u, tag: 'Bookmark', url: u }); });
  items.push({ label: 'RustBrowser', sub: SITE + '/', tag: 'Situs ini', url: SITE + '/' });
  items.push({ label: 'Output terakhir', sub: SITE + '/output', tag: '', url: SITE + '/output' });
  historyGlobal.forEach(function(u){
    if(u === SITE + '/' || u === SITE + '/output') return;
    items.push({ label: u, sub: u, tag: 'Riwayat', url: u });
  });
  var shown = 0;
  items.forEach(function(it){
    if(shown >= 6) return;
    if(q && shown > 0 && it.tag !== '' && it.label.toLowerCase().indexOf(q) === -1 && it.sub.toLowerCase().indexOf(q) === -1) return;
    omniItems.push(it);
    overlayEl.appendChild(omniItem(it.label, it.sub, it.tag, it.url, shown));
    shown++;
  });
  if(shown === 0){ var fb = { label: 'Buka ' + typed, sub: resolveUrl(typed), tag: '', url: resolveUrl(typed) }; omniItems.push(fb); overlayEl.appendChild(omniItem(fb.label, fb.sub, fb.tag, fb.url, 0)); }
}

function fmtSize(b){
  if(b == null || b < 0) return '?';
  if(b >= 1024 * 1024) return (b / (1024 * 1024)).toFixed(1) + ' MB';
  if(b > 1024) return (b / 1024).toFixed(1) + ' KB';
  return b + ' B';
}
function addDownload(name, content, type){
  var blob = new Blob([content], { type: type });
  downloads.unshift({ name: name, blob: blob, size: blob.length || content.length, time: new Date().toLocaleTimeString('id-ID', {hour:'2-digit', minute:'2-digit'}) });
}
function makeDlBtn(label, ghost, onclick){
  var b = document.createElement('button');
  b.className = 'dlBtn' + (ghost ? ' ghost' : '');
  b.textContent = label;
  b.addEventListener('click', onclick);
  return b;
}
function renderDownloads(){
  var list = el('dlList');
  list.innerHTML = '';
  var badge = el('dlBadge');
  var downloadingCount = 0;
  downloads.forEach(function(d){ if(d.status === 'downloading') downloadingCount++; });
  badge.textContent = downloadingCount > 0 ? downloadingCount : downloads.length;
  badge.hidden = downloads.length === 0;
  if(!downloads.length){
    var d = document.createElement('div');
    d.className = 'dlEmpty';
    d.textContent = 'Belum ada unduhan.';
    list.appendChild(d);
    return;
  }
  downloads.forEach(function(dl){
    var row = document.createElement('div'); row.className = 'dlItem';
    var info = document.createElement('div'); info.className = 'dlInfo';
    var nm = document.createElement('div'); nm.className = 'dlName'; nm.textContent = dl.name;
    var mt = document.createElement('div'); mt.className = 'dlMeta';
    if(dl.status === 'downloading'){
      if(dl.totalBytes > 0) mt.textContent = 'Mengunduh \u2022 ' + fmtSize(dl.doneBytes || 0) + ' / ' + fmtSize(dl.totalBytes) + (dl.progress >= 0 ? ' (' + dl.progress + '%)' : '');
      else if(dl.progress >= 0) mt.textContent = 'Mengunduh \u2022 ' + dl.progress + '%';
      else mt.textContent = 'Mengunduh\u2026';
    } else if(dl.failed){
      mt.textContent = 'Gagal diunduh';
    } else if(dl.hostPath){
      mt.textContent = 'Tersimpan di folder Downloads';
    } else {
      mt.textContent = fmtSize(dl.size) + ' \u2022 ' + dl.time + ' \u2022 Selesai';
    }
    info.appendChild(nm); info.appendChild(mt);
    if(dl.hostPath && !dl.failed){
      var loc = document.createElement('div'); loc.className = 'dlMeta'; loc.textContent = dl.hostPath;
      info.appendChild(loc);
    }
    row.appendChild(info);
    if(dl.status === 'downloading'){
      row.appendChild(makeDlBtn('Batal', true, function(){ hostCall('cancelDownload', dl.url); }));
    } else if(dl.hostPath && !dl.failed){
      row.appendChild(makeDlBtn('Buka', false, function(){ hostCall('openFile', dl.hostPath); }));
      row.appendChild(makeDlBtn('Bagikan', true, function(){ hostCall('shareFile', dl.hostPath); }));
      row.appendChild(makeDlBtn('Hapus', true, function(){ hostCall('deleteFile', dl.hostPath); }));
    } else if(dl.failed && dl.url){
      row.appendChild(makeDlBtn('Coba lagi', false, function(){ hostCall('retryDownload', dl.url); }));
      row.appendChild(makeDlBtn('Hapus catatan', true, function(){
        downloads = downloads.filter(function(x){ return x !== dl; });
        renderDownloads(); saveUiState();
      }));
    } else if(!dl.hostPath && dl.blob){
      row.appendChild(makeDlBtn('Unduh', false, function(){
        if(window.hostDl && window.hostDl.saveDataUrl && dl.blob){
          var reader = new FileReader();
          reader.onload = function(){ window.hostDl.saveDataUrl(dl.name, String(reader.result), ''); };
          reader.readAsDataURL(dl.blob);
          return;
        }
        var a = document.createElement('a');
        a.href = URL.createObjectURL(dl.blob);
        a.download = dl.name;
        document.body.appendChild(a); a.click(); a.remove();
        setTimeout(function(){ URL.revokeObjectURL(a.href); }, 3000);
      }));
    }
    list.appendChild(row);
  });
}

el('backBtn').addEventListener('click', function(){ goBack(); });
el('forwardBtn').addEventListener('click', function(){ goForward(); });
el('reloadBtn').addEventListener('click', function(){
  if(isLoadingActive){
    if(HAS_HOST) hostCall('stopLoading');
    else { try{ frame.stop(); }catch(e){} }
  } else reloadPage();
});
var tabSearchEl = el('tabSearchInput');
if(tabSearchEl) tabSearchEl.addEventListener('input', function(){ renderTabList(); });
document.addEventListener('click', function(e){
  var p = el('tabPanel');
  if(p && !p.hidden && !p.contains(e.target)){
    var mb = el('menuBtn');
    if(mb && mb.contains(e.target)) return;
    p.hidden = true; restoreShellToToolbar();
  }
});
el('downloadBtn').addEventListener('click', function(e){
  e.stopPropagation();
  var p = el('dlPanel');
  p.hidden = !p.hidden;
  if(!p.hidden){ renderDownloads(); expandShellForPanel(p); }
  else restoreShellToToolbar();
});
document.addEventListener('click', function(e){
  var p = el('dlPanel');
  if(!p.hidden && !p.contains(e.target)){ p.hidden = true; restoreShellToToolbar(); }
});
urlInput.addEventListener('focus', function(){ renderOverlay(); overlayEl.hidden = false; expandShellForPanel(overlayEl); });
urlInput.addEventListener('input', function(){ renderOverlay(); overlayEl.hidden = false; expandShellForPanel(overlayEl); });
urlInput.addEventListener('blur', function(){ setTimeout(function(){ overlayEl.hidden = true; restoreShellToToolbar(); }, 180); });
urlInput.addEventListener('keydown', function(e){
  if(e.key === 'ArrowDown'){
    e.preventDefault();
    if(overlayEl.hidden){ renderOverlay(); overlayEl.hidden = false; expandShellForPanel(overlayEl); }
    if(omniItems.length){ omniSelected = Math.min(omniItems.length - 1, omniSelected + 1); highlightOmni(); }
  } else if(e.key === 'ArrowUp'){
    e.preventDefault();
    if(omniItems.length){ omniSelected = Math.max(-1, omniSelected - 1); highlightOmni(); }
  } else if(e.key === 'Enter'){
    if(omniSelected >= 0 && omniItems[omniSelected]) navigate(omniItems[omniSelected].url);
    else navigate(urlInput.value);
    urlInput.blur();
  } else if(e.key === 'Escape'){
    overlayEl.hidden = true; omniSelected = -1;
    restoreShellToToolbar();
    var t = activeTab(); if(t) urlInput.value = t.url; urlInput.blur();
  }
});
window.addEventListener('message', function(e){
  if(!e.data || typeof e.data !== 'object') return;
  if(frame && e.source && frame.contentWindow && e.source !== frame.contentWindow) return;
  var type = e.data.type;
  var boolVal = (e.data.value === true || e.data.value === 'true');
  if(type === 'rust-maker-nav') navigate(String(e.data.href || ''));
  else if(type === 'rust-maker-back') goBack();
  else if(type === 'rust-maker-unbookmark'){
    var hrefU = String(e.data.href || '');
    bookmarks = bookmarks.filter(function(b){ return (typeof b === 'string' ? b : b.url) !== hrefU; });
    saveUiState(); updateMenuNavState(); renderActive();
  } else if(type === 'rust-maker-history-remove'){
    var hrefH = String(e.data.href || '');
    historyGlobal = historyGlobal.filter(function(u){ return u !== hrefH; });
    saveUiState(); renderActive();
  } else if(type === 'rust-maker-clear-history' || type === 'rust-maker-clear-data'){
    var whatData = type === 'rust-maker-clear-history' ? 'history' : String(e.data.value || 'all');
    if(whatData === 'history' || whatData === 'all'){ bookmarks = []; historyGlobal = []; }
    hostCall('clearSiteData', whatData);
    saveUiState(); updateMenuNavState(); renderActive();
  } else if(type === 'rust-maker-set-engine'){
    if(SEARCH_ENGINES[e.data.value]){
      searchEngine = e.data.value;
      saveUiState(); updateMenuState(); renderActive();
    }
  } else if(type === 'rust-maker-set-desktop'){
    desktopMode = boolVal;
    storageSet('rustbrowser-desktop', desktopMode ? 'true' : 'false');
    saveUiState(); updateMenuState();
    hostCall('setDesktopMode', desktopMode);
    renderActive();
  } else if(type === 'rust-maker-set-adblock'){
    storageSet('rustbrowser-adblock-js', boolVal ? 'true' : 'false');
    hostCall('setAdblock', boolVal);
    renderActive();
  } else if(type === 'rust-maker-set-darkening'){
    storageSet('rustbrowser-darkening-js', boolVal ? 'true' : 'false');
    hostCall('setDarkening', boolVal);
    renderActive();
  } else if(type === 'rust-maker-set-textzoom'){
    var zoomV = parseInt(e.data.value, 10) || 100;
    storageSet('rustbrowser-textzoom-js', String(zoomV));
    hostCall('setTextZoom', zoomV);
    renderActive();
  } else if(type === 'rust-maker-set-theme'){
    storageSet('rustbrowser-theme', String(e.data.value || 'auto'));
    applyTheme();
    renderActive();
  } else if(type === 'rust-maker-default-browser'){
    hostCall('requestDefaultBrowser');
  }
});
function hostCall(fnName, a, b){
  try{
    if(window.ipc && typeof window.ipc[fnName] === 'function'){
      if(a === undefined) window.ipc[fnName]();
      else if(b === undefined) window.ipc[fnName](a);
      else window.ipc[fnName](a, b);
      return true;
    }
  }catch(e){}
  return false;
}
function closeMenu(){ var p = el('menuPanel'); if(p) p.hidden = true; restoreShellToToolbar(); }
function updateMenuNavState(){
  var t = activeTab();
  var backEl = el('menuBack'), fwdEl = el('menuForward'), reloadEl = el('menuReload');
  var canB = canGoBackJs(t), canF = canGoForwardJs(t);
  if(backEl) backEl.disabled = !canB;
  if(fwdEl) fwdEl.disabled = !canF;
  if(reloadEl) reloadEl.disabled = !t;
  var bb = el('backBtn'), fb = el('forwardBtn'), rb2 = el('reloadBtn');
  if(bb) bb.disabled = !canB;
  if(fb) fb.disabled = !canF;
  if(rb2) rb2.disabled = !t;
  var bs = el('bookmarkState');
  if(bs){
    var isBm = false;
    if(t) bookmarks.forEach(function(b){ if((typeof b === 'string' ? b : b.url) === t.url) isBm = true; });
    bs.textContent = isBm ? 'Aktif' : 'Nonaktif';
  }
}
function updateMenuState(){
  updateMenuNavState();
  var ds = el('desktopState');
  if(ds) ds.textContent = desktopMode ? 'Aktif' : 'Nonaktif';
  var btns = document.querySelectorAll('.segBtn');
  for(var i = 0; i < btns.length; i++) btns[i].classList.toggle('active', btns[i].dataset.engine === searchEngine);
  var reopenEl = el('menuReopen');
  if(reopenEl) reopenEl.disabled = closedTabs.length === 0;
  var reopenState = el('reopenState');
  if(reopenState) reopenState.textContent = closedTabs.length ? String(closedTabs.length) : '';
  var tabCountState = el('tabCountState');
  if(tabCountState) tabCountState.textContent = String(tabs.length);
}
function currentFullUrl(){
  var t = activeTab();
  return t ? 'https://' + t.url : SITE + '/';
}
el('menuBtn').addEventListener('click', function(e){
  e.stopPropagation();
  updateMenuState();
  var p = el('menuPanel');
  p.hidden = !p.hidden;
  if(!p.hidden) expandShellForPanel(p);
  else restoreShellToToolbar();
});
document.addEventListener('click', function(e){
  var p = el('menuPanel');
  if(p && !p.hidden && !p.contains(e.target)){ p.hidden = true; restoreShellToToolbar(); }
});
el('menuNewTab').addEventListener('click', function(){
  closeMenu(); newTab(); renderActive(); urlInput.focus(); urlInput.select();
});
el('menuBack').addEventListener('click', function(){ closeMenu(); goBack(); });
el('menuForward').addEventListener('click', function(){ closeMenu(); goForward(); });
el('menuReload').addEventListener('click', function(){ closeMenu(); reloadPage(); });
el('menuDesktop').addEventListener('click', function(){
  desktopMode = !desktopMode;
  storageSet('rustbrowser-desktop', desktopMode ? 'true' : 'false');
  saveUiState(); updateMenuState();
  hostCall('setDesktopMode', desktopMode);
  closeMenu();
});
el('menuFind').addEventListener('click', function(){ closeMenu(); hostCall('showFind'); });
el('menuZoomIn').addEventListener('click', function(){ closeMenu(); hostCall('zoomIn'); });
el('menuZoomOut').addEventListener('click', function(){ closeMenu(); hostCall('zoomOut'); });
el('menuShare').addEventListener('click', function(){
  var t = activeTab(); closeMenu();
  hostCall('sharePage', t ? t.title : 'RustBrowser', currentFullUrl());
});
el('menuCopy').addEventListener('click', function(){ closeMenu(); hostCall('copyText', currentFullUrl(), 'URL tersalin'); });
el('menuExternal').addEventListener('click', function(){ closeMenu(); hostCall('openExternal', currentFullUrl()); });
el('menuClearDownloads').addEventListener('click', function(){
  downloads = []; renderDownloads(); saveUiState(); closeMenu();
});
el('menuClearData').addEventListener('click', function(){
  if(!confirm('Hapus bookmark dan riwayat penelusuran yang tersimpan?')) return;
  bookmarks = []; historyGlobal = []; hostCall('clearSiteData', 'history'); saveUiState();
  updateMenuNavState();
  closeMenu();
});
el('menuHome').addEventListener('click', function(){ closeMenu(); navigate(SITE + '/'); });
el('menuTabs').addEventListener('click', function(){ closeMenu(); toggleTabPanel(); });
el('menuIncognito').addEventListener('click', function(){
  closeMenu(); newTab(undefined, true); renderActive(); urlInput.focus(); urlInput.select();
});
el('menuReopen').addEventListener('click', function(){ closeMenu(); reopenClosedTab(); });
el('menuDuplicate').addEventListener('click', function(){ closeMenu(); duplicateTab(); });
el('menuReader').addEventListener('click', function(){ closeMenu(); hostCall('readerMode'); });
el('menuPrint').addEventListener('click', function(){ closeMenu(); hostCall('printPage'); });
el('menuSavePage').addEventListener('click', function(){ closeMenu(); hostCall('savePage'); });
el('menuSettings').addEventListener('click', function(){ closeMenu(); navigate(SITE + '/settings'); });
el('menuClearCookies').addEventListener('click', function(){
  if(!confirm('Hapus semua cookie situs? Sesi login akan hilang.')) return;
  hostCall('clearSiteData', 'cookies'); closeMenu();
});
el('menuClearCache').addEventListener('click', function(){
  if(!confirm('Bersihkan cache halaman?')) return;
  hostCall('clearSiteData', 'cache'); closeMenu();
});
el('menuCloseTabs').addEventListener('click', function(){
  var oldTabs = tabs.slice();
  oldTabs.forEach(function(t){
    closedTabs.push({ url: t.url, history: t.history.slice(), hIndex: t.hIndex, title: t.title, incognito: !!t.incognito, favicon: t.favicon || null });
    if(HAS_HOST){ try{ window.ipc.postMessage('rust-maker-close-tab:' + t.id); }catch(e){} }
  });
  while(closedTabs.length > 5) closedTabs.shift();
  tabs = []; activeTabId = null;
  newTab(); renderActive(); closeMenu();
  urlInput.focus(); urlInput.select();
});
var segBtns = document.querySelectorAll('.segBtn');
for(var segI = 0; segI < segBtns.length; segI++){
  segBtns[segI].addEventListener('click', function(){
    searchEngine = this.dataset.engine;
    saveUiState(); updateMenuState();
  });
}
function applyTheme(){
  var pref = storageGet('rustbrowser-theme') || 'auto';
  var light = pref === 'light' || (pref === 'auto' && window.matchMedia && window.matchMedia('(prefers-color-scheme: light)').matches);
  if(document.body) document.body.classList.toggle('light', !!light);
}
function applyI18n(){
  var lang = String(navigator.language || 'id').toLowerCase();
  if(lang.indexOf('en') !== 0) return;
  document.documentElement.setAttribute('lang', 'en');
  var nodes = document.querySelectorAll('[data-en]');
  for(var i = 0; i < nodes.length; i++) nodes[i].textContent = nodes[i].getAttribute('data-en');
  var phNodes = document.querySelectorAll('[data-en-ph]');
  for(var j = 0; j < phNodes.length; j++) phNodes[j].setAttribute('placeholder', phNodes[j].getAttribute('data-en-ph'));
}
if(window.matchMedia){
  var schemeMq = window.matchMedia('(prefers-color-scheme: light)');
  if(schemeMq.addEventListener) schemeMq.addEventListener('change', function(){
    if((storageGet('rustbrowser-theme') || 'auto') === 'auto') applyTheme();
  });
}
applyTheme();
applyI18n();
var __restoredState = false;
try{ __restoredState = loadUiState(); }catch(e){}
if(START_OUTPUT && START_OUTPUT.trim()){
  addDownload('output.txt', START_OUTPUT, 'text/plain');
  addDownload('halaman.html', START_PAGE || '', 'text/html');
}
function __androidBack(){
  var t = activeTab();
  if(!t) return false;
  if(t.hIndex > 0 || (externalActive && t.nativeCanBack)){
    goBack();
    return true;
  }
  return false;
}
window.__androidBack = __androidBack;
if(!__restoredState) newTab(SITE + '/');
renderDownloads();
renderActive();
