/* GamesSU Manager WebUI — shared helpers */
(function () {
  'use strict';

  var GS = window.GS = window.GS || {};

  GS.esc = function (s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  };

  GS.attr = function (s) { return GS.esc(s).replace(/\n/g, ' '); };

  GS.q = function (s) { return "'" + String(s).replace(/'/g, "'\\''") + "'"; };

  GS.toast = function (m) {
    var t = document.getElementById('toast');
    if (!t) {
      t = document.createElement('div'); t.id = 'toast'; t.className = 'toast';
      document.body.appendChild(t);
    }
    t.textContent = m; t.classList.add('show');
    clearTimeout(GS._toastTimer);
    GS._toastTimer = setTimeout(function () { t.classList.remove('show'); }, 1900);
  };

  GS.fmtSize = function (bytes) {
    var n = Number(bytes);
    if (!isFinite(n) || n < 0) return '—';
    if (n < 1024) return n + ' B';
    var u = ['KB', 'MB', 'GB', 'TB'], i = -1;
    do { n /= 1024; i++; } while (n >= 1024 && i < u.length - 1);
    return n.toFixed(n >= 100 ? 0 : 1) + ' ' + u[i];
  };

  GS.iconClass = function (name, isDir) {
    if (isDir) return 'folder';
    var ext = (String(name).split('.').pop() || '').toLowerCase();
    if (/^(jpg|jpeg|png|gif|webp|bmp|svg|heic|ico)$/.test(ext)) return 'image';
    if (/^(mp4|mkv|avi|mov|webm|3gp|flv|ts)$/.test(ext)) return 'video';
    if (/^(mp3|flac|wav|ogg|m4a|aac|opus|mid)$/.test(ext)) return 'audio';
    if (/^(zip|rar|7z|tar|gz|bz2|xz|tgz|apk|jar)$/.test(ext)) return 'zip';
    if (/^(apk|xapk|apks)$/.test(ext)) return 'apk';
    if (/^(sh|bash|zsh|py|js|ts|kt|java|c|cc|cpp|h|rs|go|lua|json|xml|html|css|mjs|mtsx|conf|prop|rc)$/.test(ext)) return 'code';
    if (/^(txt|md|log|ini|cfg|csv|yaml|yml)$/.test(ext)) return 'text';
    if (ext === 'pdf') return 'pdf';
    return 'file';
  };

  GS.isTextName = function (name) {
    var ext = (String(name).split('.').pop() || '').toLowerCase();
    return /^(txt|md|log|ini|cfg|csv|yaml|yml|sh|bash|zsh|ash|rc|prop|conf|json|xml|html|htm|css|js|mjs|mtsx|ts|tsx|kt|java|c|cc|cpp|h|hpp|rs|go|lua|py|gradle|mk|toml|cfg)$/.test(ext);
  };

  GS.iconHtml = function (name, isDir, cls) {
    return '<div class="fi ' + (cls || GS.iconClass(name, isDir)) + '"></div>';
  };

  GS.join = function (p, n) {
    if (p === '/' || !p) return '/' + n;
    return p.replace(/\/+$/, '') + '/' + n;
  };

  GS.parent = function (p) {
    if (!p || p === '/') return '/';
    var a = p.split('/').filter(Boolean); a.pop();
    return a.length ? '/' + a.join('/') : '/';
  };

  GS.basename = function (p) {
    if (!p) return '/';
    var t = String(p).replace(/\/+$/, '');
    return t.substring(t.lastIndexOf('/') + 1) || '/';
  };

  GS.extend = function (target) {
    for (var i = 1; i < arguments.length; i++) {
      var src = arguments[i] || {};
      for (var k in src) if (Object.prototype.hasOwnProperty.call(src, k)) target[k] = src[k];
    }
    return target;
  };

  GS.getPref = function (key, fallback) {
    try { var v = localStorage.getItem('gs_' + key); return v == null ? fallback : JSON.parse(v); }
    catch (e) { return fallback; }
  };

  GS.setPref = function (key, value) {
    try { localStorage.setItem('gs_' + key, JSON.stringify(value)); } catch (e) {}
  };

  /* ---------- shared sheet ---------- */
  GS.sheet = function (title, html) {
    var s = document.getElementById('sheet');
    if (!s) {
      s = document.createElement('div'); s.id = 'sheet'; s.className = 'sheet';
      s.innerHTML = '<div class="card"><h3 id="sheetTitle"></h3><div id="sheetBody"></div>' +
        '<div class="row"><button class="btn ghost" onclick="GS.closeSheet()">关闭</button></div></div>';
      document.body.appendChild(s);
      s.addEventListener('click', function (e) { if (e.target === s) GS.closeSheet(); });
    }
    document.getElementById('sheetTitle').textContent = title || '';
    document.getElementById('sheetBody').innerHTML = html || '';
    s.classList.add('show');
  };
  GS.closeSheet = function () {
    var s = document.getElementById('sheet'); if (s) s.classList.remove('show');
  };

  /* ---------- theme ---------- */
  GS.initTheme = function () {
    try {
      var theme = JSON.parse(ksu_manager.getTheme() || '{}');
      if (theme.accent) {
        document.documentElement.style.setProperty('--accent', theme.accent);
      }
      document.body.classList.toggle('dark', !!theme.dark);
    } catch (e) {}
  };

  /* ---------- JS-side first guard layer ---------- */
  GS.danger = [
    /\brm\s+(-[a-z]+\s+)*\/(?:\s|$|\*)/i,
    /\brm\s+(-[a-z]+\s+)*\/(data|system|vendor|product|metadata|persist|boot|dev|proc|sys|efs|modem|mnt|storage)\b/i,
    /\b(mkfs(\.\w+)?|mke2fs|wipefs|sgdisk|gdisk|sfdisk|parted|fdisk|blkdiscard|flash_erase|nandwrite)\b/i,
    /\bdd\b[^|;&]*\bof=\s*\/dev\/(block|sd|mmcblk|nvme|disk)/i,
    />+\s*\/dev\/block/i,
    /\bflash\s+\/dev\/block/i,
    /\bfastboot\b[\s\S]*\b(flash|erase|format)\b/i,
    /\brm\b[^|;&]*\/data\/adb\/modules\/(youxiyc|youxiyc_guard)/i
  ];
  GS.isDanger = function (cmd) {
    var n = String(cmd).toLowerCase().replace(/\$\{ifs[a-z%:-]*\}/g, ' ').replace(/\$ifs\b/g, ' ')
      .replace(/\\/g, '').replace(/["']/g, '').replace(/\s+/g, ' ');
    return GS.danger.some(function (r) { return r.test(n); });
  };
  GS.exec = function (cmd) {
    if (GS.isDanger(cmd)) { GS.toast('⛔ 已拦截：疑似格机/毁机指令'); return ''; }
    try { return ksu.exec(cmd) || ''; } catch (e) { return ''; }
  };

  /* ---------- password gate ---------- */
  GS.requireUnlock = function (onUnlocked) {
    if (sessionStorage.getItem('gs_unlocked') === '1') { onUnlocked(); return; }
    var old = document.getElementById('unlock');
    if (old) old.remove();
    var div = document.createElement('div');
    div.id = 'unlock';
    div.innerHTML = '<div class="box"><h2>GamesSU 管理器</h2><p>输入管理 WebUI 密码解锁，默认 917813</p>' +
      '<input class="field" id="unlockPass" type="password" inputmode="numeric" placeholder="WebUI 密码">' +
      '<div class="row"><button class="btn primary block" id="unlockBtn">解锁</button></div>' +
      '<div class="hint" style="margin-top:10px;color:var(--muted);font-size:12px">恢复入口：拨号 *#*#78#*#*</div></div>';
    document.body.appendChild(div);
    function tryUnlock() {
      var v = document.getElementById('unlockPass').value || '';
      var ok = false;
      try { ok = ksu_manager.verifyPassword(v); } catch (e) {}
      if (ok) {
        sessionStorage.setItem('gs_unlocked', '1');
        div.remove();
        onUnlocked();
      } else {
        GS.toast('密码错误');
        document.getElementById('unlockPass').value = '';
      }
    }
    document.getElementById('unlockBtn').onclick = tryUnlock;
    document.getElementById('unlockPass').addEventListener('keydown', function (e) {
      if (e.key === 'Enter') tryUnlock();
    });
    setTimeout(function () {
      try { document.getElementById('unlockPass').focus(); } catch (e) {}
    }, 100);
  };

  /* ---------- tiny UI helpers ---------- */
  GS.spinner = function (label) {
    return '<div class="empty"><span class="spin"></span> ' + GS.esc(label || '加载中…') + '</div>';
  };

  GS.formatTime = function (value) {
    if (!value) return '';
    var d = new Date(String(value).replace(' ', 'T'));
    if (isNaN(d.getTime())) return String(value);
    function p(n) { return n < 10 ? '0' + n : '' + n; }
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
  };

  GS.hexColor = function (c, fallback) {
    return /^#[0-9a-f]{6}$/i.test(c || '') ? c : (fallback || '#ff7fb0');
  };

  document.addEventListener('DOMContentLoaded', function () {
    GS.initTheme();
  });
})();
