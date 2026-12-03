/* TV Agent in-page helper library (window.TW). Injected at page finish. */
(function () {
  if (window.TW && window.TW.__v === 1) return;
  var TW = { __v: 1 };

  function el(s) { return typeof s === 'string' ? document.querySelector(s) : s; }
  function vis(e) {
    if (!e) return false;
    var r = e.getBoundingClientRect();
    if (r.width < 1 || r.height < 1) return false;
    var st = getComputedStyle(e);
    return st.visibility !== 'hidden' && st.display !== 'none' && st.opacity !== '0';
  }
  function esc(s) { return (window.CSS && CSS.escape) ? CSS.escape(s) : s.replace(/[^a-zA-Z0-9_-]/g, '\\$&'); }
  function uniqSel(e) {
    if (e.id) return '#' + esc(e.id);
    var parts = [], n = e;
    while (n && n !== document.body && parts.length < 12) {
      var tag = n.tagName.toLowerCase();
      var p = n.parentElement;
      if (!p) break;
      var sib = Array.prototype.filter.call(p.children, function (c) { return c.tagName === n.tagName; });
      parts.unshift(tag + (sib.length > 1 ? ':nth-of-type(' + (sib.indexOf(n) + 1) + ')' : ''));
      n = p;
    }
    return 'body>' + parts.join('>');
  }
  function vv() {
    var v = window.visualViewport;
    return { dpr: window.devicePixelRatio || 1, ox: v ? v.offsetLeft : 0, oy: v ? v.offsetTop : 0, scale: v ? v.scale : 1 };
  }
  function fire(e, x, y) {
    var base = { bubbles: true, cancelable: true, view: window, clientX: x, clientY: y, button: 0 };
    ['pointerover', 'pointerenter', 'pointerdown', 'mousedown'].forEach(function (t) {
      try { e.dispatchEvent(t.indexOf('pointer') === 0 ? new PointerEvent(t, base) : new MouseEvent(t, base)); } catch (err) {}
    });
    if (e.focus) try { e.focus(); } catch (err) {}
    ['pointerup', 'mouseup', 'click'].forEach(function (t) {
      try { e.dispatchEvent(t.indexOf('pointer') === 0 ? new PointerEvent(t, base) : new MouseEvent(t, base)); } catch (err) {}
    });
  }

  TW.q = function (s) { return document.querySelector(s); };
  TW.all = function (s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
  TW.selOf = function (e) { return e ? uniqSel(e) : null; };

  /* Real desktop layout: rewrite the viewport meta so Chromium's LAYOUT viewport
     becomes `width` CSS px (innerWidth changes -> the SPA reflows for real).
     width=0 restores mobile. A guard re-applies it if the page overwrites it. */
  TW.setViewport = function (width) {
    function meta() {
      var m = document.querySelector('meta[name=viewport]');
      if (!m) { m = document.createElement('meta'); m.name = 'viewport'; document.head.appendChild(m); }
      return m;
    }
    var content = width > 0 ? 'width=' + width : 'width=device-width, initial-scale=1';
    meta().setAttribute('content', content);
    if (window.__twVpObs) { window.__twVpObs.disconnect(); window.__twVpObs = null; }
    if (width > 0) {
      window.__twVpObs = new MutationObserver(function () {
        var m = document.querySelector('meta[name=viewport]');
        if (!m || m.getAttribute('content') !== content) meta().setAttribute('content', content);
      });
      window.__twVpObs.observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
    }
    return { innerWidth: window.innerWidth, content: content };
  };

  /* Center of element in CSS px + viewport mapping info (for real taps).
     Scrolls the element into view first if it is outside the viewport. */
  TW.center = function (s) {
    var e = el(s);
    if (!e) return null;
    var r = e.getBoundingClientRect();
    if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) {
      try { e.scrollIntoView({ block: 'center', inline: 'center' }); } catch (err) { e.scrollIntoView(); }
      r = e.getBoundingClientRect();
    }
    var m = vv();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2, w: r.width, h: r.height, dpr: m.dpr, ox: m.ox, oy: m.oy, scale: m.scale };
  };

  /* Synthetic click (fallback when accessibility bridge is off). */
  TW.click = function (s) {
    var e = el(s);
    if (!e) return false;
    try { e.scrollIntoView({ block: 'center', inline: 'center' }); } catch (err) { e.scrollIntoView(); }
    var r = e.getBoundingClientRect();
    fire(e, r.left + r.width / 2, r.top + r.height / 2);
    return true;
  };

  /* Synthetic tap at CSS page coordinates. */
  TW.tapCss = function (x, y) {
    var e = document.elementFromPoint(x, y);
    if (!e) return false;
    fire(e, x, y);
    return true;
  };

  /* React-safe value setting + input/change events (+ optional human cadence). */
  TW.type = function (s, text, opts) {
    var e = s ? el(s) : document.activeElement;
    if (!e) return false;
    if (e.focus) e.focus();
    var str = String(text == null ? '' : text);
    if (e.isContentEditable) {
      e.textContent = str;
      e.dispatchEvent(new InputEvent('input', { bubbles: true, data: str, inputType: 'insertText' }));
      return true;
    }
    var proto = e instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var setter = Object.getOwnPropertyDescriptor(proto, 'value');
    if (setter && setter.set) setter.set.call(e, str); else e.value = str;
    e.dispatchEvent(new Event('input', { bubbles: true }));
    e.dispatchEvent(new Event('change', { bubbles: true }));
    if (opts && opts.submit) TW.press('Enter');
    return true;
  };

  TW.press = function (name) {
    var e = document.activeElement || document.body;
    var codes = { Enter: 13, Escape: 27, Tab: 9, Backspace: 8, Delete: 46, ArrowUp: 38, ArrowDown: 40, ArrowLeft: 37, ArrowRight: 39, Space: 32 };
    var kc = codes[name] || (name.length === 1 ? name.toUpperCase().charCodeAt(0) : 0);
    var init = { bubbles: true, cancelable: true, key: name === 'Space' ? ' ' : name, code: name, keyCode: kc, which: kc };
    e.dispatchEvent(new KeyboardEvent('keydown', init));
    e.dispatchEvent(new KeyboardEvent('keypress', init));
    e.dispatchEvent(new KeyboardEvent('keyup', init));
    return true;
  };

  TW.intoView = function (s) {
    var e = el(s);
    if (!e) return false;
    e.scrollIntoView({ block: 'center', inline: 'center', behavior: 'instant' in document.documentElement.style ? 'instant' : 'auto' });
    return true;
  };

  TW.text = function (s, limit) {
    var e = s ? el(s) : document.body;
    if (!e) return null;
    return (e.innerText || '').replace(/\n{3,}/g, '\n\n').slice(0, limit || 8000);
  };

  /* Cheap "vision": all visible interactive elements with unique selectors. */
  TW.elements = function (limit) {
    var sel = 'a,button,input,select,textarea,[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[role=checkbox],[role=combobox],[onclick],[contenteditable=true],[data-name]';
    var out = [], seen = [];
    var nodes = document.querySelectorAll(sel);
    for (var i = 0; i < nodes.length && out.length < (limit || 150); i++) {
      var e = nodes[i];
      if (!vis(e) || seen.indexOf(e) >= 0) continue;
      seen.push(e);
      var r = e.getBoundingClientRect();
      if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) continue;
      var t = (e.innerText || e.value || e.getAttribute('aria-label') || e.getAttribute('title') || e.placeholder || '').trim().replace(/\s+/g, ' ').slice(0, 80);
      out.push({
        i: out.length, sel: uniqSel(e), tag: e.tagName.toLowerCase(),
        role: e.getAttribute('role') || null, type: e.getAttribute('type') || null,
        text: t, aria: e.getAttribute('aria-label') || null, name: e.getAttribute('data-name') || null,
        x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width), h: Math.round(r.height)
      });
    }
    return out;
  };

  /* Promise: resolve when selector exists (MutationObserver). */
  TW.wait = function (s, timeout) {
    return new Promise(function (res, rej) {
      var e = el(s);
      if (e) { res(true); return; }
      var mo = new MutationObserver(function () {
        if (el(s)) { mo.disconnect(); clearTimeout(t); res(true); }
      });
      mo.observe(document.documentElement, { childList: true, subtree: true, attributes: true });
      var t = setTimeout(function () { mo.disconnect(); rej(new Error('timeout waiting for ' + s)); }, timeout || 15000);
    });
  };

  /* Find visible elements by text (case-insensitive substring). */
  TW.find = function (text, limit) {
    var t = String(text || '').toLowerCase();
    if (!t) return [];
    var out = [], nodes = document.querySelectorAll('a,button,input,select,textarea,label,span,div,td,th,li,[role]');
    for (var i = 0; i < nodes.length && out.length < (limit || 40); i++) {
      var e = nodes[i];
      if (!vis(e)) continue;
      var tx = (e.innerText || e.value || e.getAttribute('aria-label') || '').trim().replace(/\s+/g, ' ');
      if (!tx || tx.length > 120 || tx.toLowerCase().indexOf(t) < 0) continue;
      var r = e.getBoundingClientRect();
      if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) continue;
      out.push({ i: out.length, sel: uniqSel(e), tag: e.tagName.toLowerCase(), text: tx.slice(0, 80), x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width), h: Math.round(r.height) });
    }
    return out;
  };

  /* Promise: resolve when selector disappears. */
  TW.waitGone = function (s, timeout) {
    return new Promise(function (res, rej) {
      if (!el(s)) { res(true); return; }
      var mo = new MutationObserver(function () {
        if (!el(s)) { mo.disconnect(); clearTimeout(t); res(true); }
      });
      mo.observe(document.documentElement, { childList: true, subtree: true, attributes: true });
      var t = setTimeout(function () { mo.disconnect(); rej(new Error('timeout waiting gone ' + s)); }, timeout || 15000);
    });
  };

  /* Dark page mode (CSS invert trick; re-inverts media/canvas). */
  TW.setDark = function (on) {
    var s = document.getElementById('__tw_dark');
    if (on && !s) {
      s = document.createElement('style');
      s.id = '__tw_dark';
      s.textContent = 'html{filter:invert(1) hue-rotate(180deg) !important;background:#fff !important}'
        + 'img,video,canvas,iframe,[style*="background-image"]{filter:invert(1) hue-rotate(180deg) !important}';
      (document.head || document.documentElement).appendChild(s);
    }
    if (!on && s) s.remove();
    return !!document.getElementById('__tw_dark');
  };

  /* ================= content extraction (parity with the Minis browser tool) ================= */
  function clean(t) { return (t == null ? '' : String(t)).replace(/\r/g, '').replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim(); }
  function txt(e) { return e ? clean(e.innerText || e.textContent || '') : ''; }
  function inSet(list, v) { return list.split(',').indexOf(v) >= 0; }

  /* Readable body: score candidate containers by text density (non-link text share) and
     block-element weight, then serialize the winner as markdown-ish text.
     Returns {title, url, text, chars, blocks, truncated, byline, node}. */
  TW.readable = function (limit) {
    limit = limit || 20000;
    var NOISE = /(^|[ _-])(cookie|consent|gdpr|advert|ads?|banner|promo|subscribe|newsletter|share|social|comment|related|sidebar|menu|nav|footer|breadcrumb|paywall|login|signin|popup|modal|toolbar)([ _-]|$)/i;
    var DROP = 'script,style,noscript,svg,iframe,canvas,template,form,select,optgroup,button';
    function density(e) {
      var t = txt(e);
      if (t.length < 60) return 0;
      var as = e.querySelectorAll('a'), la = 0;
      for (var i = 0; i < as.length; i++) la += txt(as[i]).length;
      return 1 - Math.min(1, la / t.length);
    }
    function score(e) {
      var r = e.getBoundingClientRect();
      if (r.width < 120 || r.height < 60) return 0;
      var t = txt(e);
      if (t.length < 120) return 0;
      var d = density(e);
      var blocks = e.querySelectorAll('p,li,td,th,pre,blockquote,h1,h2,h3,h4').length;
      var pen = (NOISE.test(String(e.className || '')) || NOISE.test(String(e.id || ''))) ? 0.2 : 1;
      return t.length * (0.3 + 0.7 * d) * (1 + Math.min(2, blocks / 10)) * pen;
    }
    var cands = document.querySelectorAll('article,main,section,[role=main],[itemprop=articleBody],div[class*=content],div[id*=content],div[class*=article],div[class*=post],div[class*=story],div[class*=entry],body');
    var best = null, bs = 0;
    for (var i = 0; i < cands.length; i++) {
      var s = score(cands[i]);
      if (s > bs) { bs = s; best = cands[i]; }
    }
    if (!best) best = document.body;
    var title = '';
    try {
      var og = document.querySelector('meta[property="og:title"],meta[name=twitter:title]');
      title = og ? clean(og.getAttribute('content')) : '';
    } catch (e) {}
    if (!title) { var h1 = best.querySelector('h1') || document.querySelector('h1'); title = h1 ? txt(h1) : clean(document.title); }
    var byline = '';
    try {
      var b = document.querySelector('[rel=author],[class*=author],[class*=byline],meta[name=author]');
      byline = b ? clean(b.getAttribute('content') || txt(b)).slice(0, 120) : '';
    } catch (e) {}

    var out = [], emitted = [], blocks = 0;
    var nodes = best.querySelectorAll('h1,h2,h3,h4,h5,p,li,pre,blockquote,figcaption,dt,dd,tr');
    function insideDrop(e) {
      var n = e;
      while (n && n !== best) {
        if (inSet(DROP, (n.tagName || '').toLowerCase())) return true;
        if (NOISE.test(String(n.className || '')) || NOISE.test(String(n.id || ''))) return true;
        n = n.parentElement;
      }
      return false;
    }
    function ancestorEmitted(e) {
      var n = e.parentElement;
      while (n && n !== best) {
        for (var k = 0; k < emitted.length; k++) if (emitted[k] === n) return true;
        n = n.parentElement;
      }
      return false;
    }
    for (var j = 0; j < nodes.length; j++) {
      var e = nodes[j];
      var t = txt(e);
      if (!t || t.length > 6000) continue;
      if (insideDrop(e) || ancestorEmitted(e)) continue;
      var tag = e.tagName.toLowerCase();
      var line = null;
      if (tag === 'li') line = '- ' + t;
      else if (tag === 'tr') {
        var cs = e.querySelectorAll('th,td'), cells = [];
        for (var c = 0; c < cs.length; c++) cells.push(txt(cs[c]).slice(0, 120));
        if (!cells.length) continue;
        line = '| ' + cells.join(' | ') + ' |';
      } else if (tag === 'pre') line = '```\n' + t.slice(0, 2000) + '\n```';
      else if (tag === 'blockquote') line = '> ' + t;
      else if (tag.charAt(0) === 'h') line = new Array(parseInt(tag.charAt(1), 10) + 1).join('#') + ' ' + t;
      else line = t;
      emitted.push(e);
      blocks++;
      out.push(line);
      if (clean(out.join('\n\n')).length > limit + 2000) break;
    }
    if (!out.length) {
      var raw = txt(best);
      out = raw ? [raw] : [];
      blocks = out.length;
    }
    var text = clean(out.join('\n\n'));
    var truncated = text.length > limit;
    return {
      title: title.slice(0, 300), url: location.href, byline: byline,
      text: text.slice(0, limit), chars: text.length, blocks: blocks,
      truncated: truncated, node: best === document.body ? 'body' : uniqSel(best)
    };
  };

  /* Cheap structural overview: landmarks + interesting containers as an indented tree,
     with own-text and geometry. Mirrors get_backbone. */
  TW.backbone = function (depth, nodes) {
    depth = depth || 6; nodes = nodes || 250;
    var LAND = 'html,body,header,nav,main,section,article,aside,footer,form,ul,ol,dl,table,thead,tbody,tr,figure,figcaption,dialog,fieldset,details';
    var SKIP = 'script,style,noscript,svg,iframe,template,canvas,picture,source,meta,link';
    var out = [], count = 0;
    function label(e, d) {
      var s = e.tagName.toLowerCase();
      if (e.id) s += '#' + e.id;
      var cl = clean(String(e.className || '')).split(' ');
      var keep = [];
      for (var i = 0; i < cl.length && keep.length < 2; i++) if (cl[i]) keep.push(cl[i]);
      if (keep.length) s += '.' + keep.join('.');
      var role = e.getAttribute('role'); if (role) s += '[role=' + role + ']';
      var nm = e.getAttribute('data-name') || e.getAttribute('aria-label') || e.getAttribute('placeholder');
      if (nm) s += ' {' + clean(nm).slice(0, 40) + '}';
      var r = e.getBoundingClientRect();
      s += ' ' + Math.round(r.width) + 'x' + Math.round(r.height) + '@y' + Math.round(r.top);
      return new Array(d > 1 ? d : 1).join('  ') + s;
    }
    function interesting(e) {
      if (inSet(LAND, (e.tagName || '').toLowerCase())) return true;
      if (e.id) return true;
      if (e.getAttribute('role') || e.getAttribute('data-name') || e.getAttribute('aria-label')) return true;
      return /(btn|button|card|list|menu|tab|panel|modal|header|footer|nav|main|item|row|cell|chart|pane|dialog|drawer|slider|toolbar|price|quote|symbol|order|trade)/i.test(String(e.className || ''));
    }
    function ownText(e) {
      var t = '';
      for (var j = 0; j < e.childNodes.length; j++) {
        var n = e.childNodes[j];
        if (n.nodeType === 3) t += ' ' + n.nodeValue;
      }
      return clean(t);
    }
    function walk(e, d) {
      if (count >= nodes || d > depth) return;
      var kids = e.children || [];
      for (var i = 0; i < kids.length; i++) {
        var k = kids[i];
        if (inSet(SKIP, (k.tagName || '').toLowerCase())) continue;
        if (!vis(k)) continue;
        if (interesting(k)) {
          count++;
          var ot = ownText(k);
          out.push(label(k, d) + (ot ? '  «' + ot.slice(0, 70) + '»' : ''));
          walk(k, d + 1);
        } else {
          walk(k, d);
        }
      }
    }
    if (document.body) walk(document.body, 1);
    return { url: location.href, title: clean(document.title).slice(0, 200), nodes: count, maxDepth: depth, maxNodes: nodes, tree: out };
  };

  /* Visible + hidden anchors with absolute href. Mirrors get_links. */
  TW.links = function (limit) {
    limit = limit || 120;
    var as = document.querySelectorAll('a[href],area[href]'), out = [], seen = {};
    for (var i = 0; i < as.length && out.length < limit; i++) {
      var a = as[i], h = a.href || a.getAttribute('href') || '';
      if (!h || h.indexOf('javascript:') === 0 || seen[h]) continue;
      seen[h] = 1;
      var r = a.getBoundingClientRect();
      out.push({
        text: (txt(a) || clean(a.getAttribute('aria-label') || a.getAttribute('title') || '')).slice(0, 140),
        href: h, visible: r.width > 0 && r.height > 0, sel: uniqSel(a)
      });
    }
    return { count: out.length, links: out };
  };

  /* Real table extraction (index<0 = first 8 tables). Mirrors extract_table. */
  TW.tables = function (index, limit) {
    index = (index == null ? -1 : index); limit = limit || 60;
    var tl = document.querySelectorAll('table,[role=table]'), out = [];
    for (var i = 0; i < tl.length; i++) {
      if (out.length >= (index < 0 ? 8 : 1)) break;
      if (index >= 0 && i !== index) continue;
      var e = tl[i], rows = [], cells = 0;
      var trs = e.querySelectorAll('tr');
      for (var j = 0; j < trs.length && rows.length < limit; j++) {
        var cs = trs[j].querySelectorAll('th,td'), row = [];
        for (var k = 0; k < cs.length; k++) row.push(txt(cs[k]).slice(0, 100));
        if (!row.length) continue;
        cells += row.length;
        rows.push(row);
      }
      var cap = e.querySelector('caption');
      out.push({ i: i, caption: cap ? txt(cap).slice(0, 120) : '', rows: rows, rowCount: rows.length, cellCount: cells, sel: uniqSel(e) });
    }
    return { found: tl.length, tables: out };
  };

  /* Scroll-collector building block: one snapshot of repeated content blocks.
     With sel given, that selector is used; otherwise the dominant repeated
     container on screen is auto-detected. Returns a flat array (server dedupes). */
  TW.collect = function (sel, limit) {
    limit = limit || 700;
    var nodes = [];
    if (sel) {
      nodes = Array.prototype.slice.call(document.querySelectorAll(sel));
    } else {
      var cand = Array.prototype.slice.call(document.querySelectorAll('article,li,tr,section,[role=listitem],[data-testid],[class*=item],[class*=card],[class*=post],[class*=row]'));
      var groups = {}, g;
      for (var i = 0; i < cand.length; i++) {
        var e = cand[i];
        if (!vis(e)) continue;
        var t = txt(e);
        if (t.length < 20 || t.length > 6000) continue;
        g = e.tagName + '.' + clean(String(e.className || '')).split(' ')[0];
        (groups[g] = groups[g] || []).push(e);
      }
      var best = null, bn = 0;
      for (g in groups) if (groups[g].length > bn) { bn = groups[g].length; best = groups[g]; }
      nodes = best || [];
    }
    var out = [];
    for (var j = 0; j < nodes.length && out.length < 80; j++) {
      var n = nodes[j];
      if (!vis(n)) continue;
      var tx = txt(n);
      if (!tx) continue;
      out.push({ sel: uniqSel(n), tag: n.tagName.toLowerCase(), text: tx.slice(0, limit) });
    }
    return out;
  };

  /* Runtime errors go to the console ring (GET /console), the single channel for
     page exceptions — same role as the Minis browser get_console. */
  window.addEventListener('error', function (ev) {
    try { TWNative.event('CONSOLE error pageerror: ' + String(ev.message || '').slice(0, 300) + ' @' + String(ev.filename || '').slice(-60) + ':' + ev.lineno); } catch (e) {}
  });
  window.addEventListener('unhandledrejection', function (ev) {
    var r = ev && ev.reason;
    var s = r instanceof Error ? String(r.stack || r.message || r) : String(r);
    try { TWNative.event('CONSOLE error unhandled: ' + s.slice(0, 300)); } catch (e) {}
  });

  /* Network failure + XHR capture hooks -> /netlog & /xhr. */
  (function () {
    var O = XMLHttpRequest.prototype.open, S = XMLHttpRequest.prototype.send, H = XMLHttpRequest.prototype.setRequestHeader;
    XMLHttpRequest.prototype.open = function (m, u) {
      this.__twM = String(m || 'GET').toUpperCase();
      this.__twUrl = String(u || '').slice(0, 420);
      this.__twHdr = {};
      this.__tw = this.__twM + ' ' + String(u).slice(0, 160);
      return O.apply(this, arguments);
    };
    XMLHttpRequest.prototype.setRequestHeader = function (k, v) {
      try { if (this.__twHdr && k) this.__twHdr[String(k).slice(0, 60)] = String(v || '').slice(0, 140); } catch (e) {}
      return H.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function (body) {
      var x = this;
      var bodySlice = '';
      try { if (typeof body === 'string') bodySlice = body.slice(0, 300); } catch (e) {}
      this.addEventListener('loadend', function () {
        try {
          if (x.status === 0 || x.status >= 400) TWNative.event('NETFAIL XHR ' + x.__tw + ' status=' + x.status);
          if (window.__twNetCapOn && x.__twUrl && x.__twUrl.indexOf('http') === 0) {
            TWNative.event('NETCAP ' + JSON.stringify({
              kind: 'xhr', method: x.__twM || 'GET', url: x.__twUrl,
              status: x.status || 0, headers: x.__twHdr || {}, body: bodySlice
            }));
          }
        } catch (e) {}
      });
      return S.apply(this, arguments);
    };
    var F = window.fetch;
    if (F) window.fetch = function () {
      var a0 = arguments[0], opts = arguments[1] || {};
      var url = typeof a0 === 'string' ? a0 : (a0 && a0.url) || '';
      var method = (opts.method || (a0 && a0.method) || 'GET').toUpperCase();
      var reqBody = '';
      if (window.__twNetCapOn) {
        try { if (typeof opts.body === 'string') reqBody = opts.body.slice(0, 300); } catch (e) {}
      }
      return F.apply(this, arguments).then(function (r) {
        if (r.status >= 400) try { TWNative.event('NETFAIL fetch ' + String(url).slice(0, 160) + ' status=' + r.status); } catch (e) {}
        if (window.__twNetCapOn) {
          try {
            if (String(url).indexOf('http') === 0) {
              TWNative.event('NETCAP ' + JSON.stringify({
                kind: 'fetch', method: method, url: String(url).slice(0, 420),
                status: r.status || 0, headers: opts.headers && typeof opts.headers === 'object' ? opts.headers : {},
                body: reqBody
              }));
            }
          } catch (e) {}
        }
        return r;
      }, function (e) {
        try { TWNative.event('NETFAIL fetch ' + String(url).slice(0, 160) + ' ' + String(e)); } catch (_) {}
        throw e;
      });
    };
  })();
  /* Console ring for GET /console: every level is captured, the original still runs. */
  (function () {
    var levels = ['log', 'info', 'warn', 'error', 'debug'];
    function fmt(a) {
      var out = [];
      for (var i = 0; i < a.length; i++) {
        var v = a[i];
        if (typeof v === 'string') out.push(v);
        else if (v instanceof Error) out.push(String(v.stack || v.message || v).slice(0, 400));
        else { try { out.push(JSON.stringify(v)); } catch (e) { out.push(String(v)); } }
      }
      return out.join(' ').replace(/\s+/g, ' ').slice(0, 500);
    }
    for (var k = 0; k < levels.length; k++) {
      (function (lv) {
        var orig = console[lv];
        if (typeof orig !== 'function') return;
        console[lv] = function () {
          try { TWNative.event('CONSOLE ' + lv + ' ' + fmt(arguments)); } catch (e) {}
          return orig.apply(console, arguments);
        };
      })(levels[k]);
    }
  })();

  /* Reading mode: replaces the page with a clean, single-column typographic view
     of the article text. Uses TW.readable() for the extraction, so it inherits the
     same noise stripping. `off` restores the original DOM. */
  TW.readMode = function (on, fontSize) {
    var ID = '__tw_reader';
    if (!on) {
      var old = document.getElementById(ID);
      if (old && old.__twRestore) old.__twRestore();
      return { on: false };
    }
    if (document.getElementById(ID)) return { on: true, already: true };
    var art = TW.readable(400000);
    if (!art || !art.text) return { on: false, error: 'no readable text found' };
    var prevHTML = document.documentElement.innerHTML;
    var prevScroll = window.scrollY;
    var wrap = document.createElement('div');
    wrap.id = ID;
    wrap.setAttribute('dir', document.documentElement.getAttribute('dir') || 'ltr');
    var fs = fontSize || 19;
    var head = '<style id="__tw_reader_style">'
      + 'html,body{background:#f7f5f2!important;margin:0!important;padding:0!important;'
      + 'font-family:Georgia,"Times New Roman",serif!important;color:#1c1b19!important;'
      + 'line-height:1.75!important;overflow:auto!important;'
      + '#__tw_reader{max-width:44em!important;margin:0 auto!important;padding:32px 20px 80px!important;'
      + 'font-size:' + fs + 'px!important;background:#f7f5f2!important;'
      + 'box-shadow:none!important;position:static!important;inset:auto!important;'
      + 'transform:none!important;z-index:auto!important;opacity:1!important;display:block!important;'
      + 'color:#1c1b19!important;max-height:none!important;overflow:visible!important;'
      + 'font-family:Georgia,"Times New Roman",serif!important;}'
      + '#__tw_reader h1{font-size:1.9em;line-height:1.25;margin:.2em 0 .5em;font-weight:700;'
      + 'background:none!important;color:#1c1b19!important;border:0!important;padding:0!important;'
      + 'text-shadow:none!important;letter-spacing:normal!important;}'
      + '#__tw_reader h2{font-size:1.4em;margin:1.6em 0 .5em;font-weight:700;background:none!important;'
      + 'color:#1c1b19!important;border:0!important;padding:0!important;}'
      + '#__tw_reader h3{font-size:1.15em;margin:1.4em 0 .4em;font-weight:700;background:none!important;color:#1c1b19!important;}'
      + '#__tw_reader p,#__tw_reader li{background:none!important;color:#1c1b19!important;'
      + 'font-size:1em!important;margin:0 0 1.05em!important;line-height:1.75!important;'
      + 'text-shadow:none!important;letter-spacing:normal!important;opacity:1!important;}'
      + '#__tw_reader blockquote{background:#eceae5!important;border-left:3px solid #b9b4a8!important;'
      + 'padding:.6em 1em!important;margin:1.2em 0!important;color:#4a4844!important;}'
      + '#__tw_reader pre{background:#eceae5!important;color:#1c1b19!important;padding:12px!important;'
      + 'overflow-x:auto!important;border-radius:6px;}'
      + '#__tw_reader a{color:#1a5fb4!important;background:none!important;}'
      + '#__tw_reader .__tw_meta{font-size:.82em;color:#6b6862;margin-bottom:1.6em;'
      + 'border-bottom:1px solid #d8d4cc;padding-bottom:.8em;font-family:system-ui,sans-serif;}'
      + '#__tw_reader .__tw_exit{position:sticky;top:0;float:right;font-family:system-ui,sans-serif;'
      + 'font-size:.75em;background:#1c1b19;color:#f7f5f2;border:0;border-radius:999px;'
      + 'padding:6px 12px;cursor:pointer;margin:-8px -6px 10px 0;}'
      + '</style>';
    var html = '<div class="__tw_exit" id="__tw_exit_btn">&#10005; ' + (document.documentElement.getAttribute('data-tw-exit') || 'Exit') + '</div>';
    html += '<h1>' + String(art.title || '').replace(/[&<>]/g, '') + '</h1>';
    if (art.byline) html += '<div class="__tw_meta">' + String(art.byline).replace(/[&<>]/g, '') + '</div>';
    html += '<div class="__tw_meta">' + String(art.url || location.href).slice(0, 160) + '</div>';
    html += '<pre style="white-space:pre-wrap;font-family:inherit;border:0;padding:0;background:none">'
         + String(art.text).replace(/[&<>]/g, '') + '</pre>';
    wrap.innerHTML = html;
    document.documentElement.setAttribute('data-tw-exit', 'Exit');
    document.body.appendChild(wrap);
    var style = document.createElement('style');
    style.id = '__tw_reader_style';
    style.textContent = head.replace(/id="__tw_reader_style"/g, '');
    document.head.appendChild(style);
    wrap.__twRestore = function () {
      var st = document.getElementById('__tw_reader_style');
      if (st && st.parentNode) st.parentNode.removeChild(st);
      var w = document.getElementById(ID);
      if (w && w.parentNode) w.parentNode.removeChild(w);
      document.documentElement.removeAttribute('data-tw-exit');
      void prevHTML; void prevScroll;
    };
    var exitBtn = document.getElementById('__tw_exit_btn');
    if (exitBtn) exitBtn.addEventListener('click', function () { if (wrap.__twRestore) wrap.__twRestore(); });
    return { on: true, title: art.title, chars: art.chars, blocks: art.blocks };
  };

  /* Media introspection: what video/audio is on the page, plus subtitle tracks. */
  TW.media = function () {
    var vids = document.querySelectorAll('video,audio');
    var out = [];
    for (var i = 0; i < vids.length && i < 20; i++) {
      var v = vids[i];
      var tracks = [];
      try {
        var tt = v.textTracks;
        for (var k = 0; k < tt.length; k++) {
          var tr = tt[k];
          var cues = [];
          try {
            for (var c = 0; c < tr.cues && c < 200; c++) cues.push(tr.cues[c].text);
          } catch (e) {}
          tracks.push({ kind: tr.kind, label: tr.label, lang: tr.language, cues: cues.length, text: cues.join('\n').slice(0, 4000) });
        }
      } catch (e) {}
      out.push({
        tag: v.tagName.toLowerCase(),
        src: (v.currentSrc || v.src || '').slice(0, 300),
        duration: Math.round(v.duration || 0),
        currentTime: Math.round(v.currentTime || 0),
        paused: !!v.paused,
        muted: !!v.muted,
        w: v.videoWidth || 0, h: v.videoHeight || 0,
        tracks: tracks
      });
    }
    return { count: out.length, media: out };
  };

  /* Selection watcher: reports the selected text to the app so it can show its own
     copy / search / share strip. The platform selection menu cannot be restyled,
     and setCustomSelectionActionModeCallback does not exist in our compileSdk. */
  (function () {
    var last = '';
    var timer = null;
    function report() {
      var t = '';
      try {
        var s = window.getSelection();
        if (s) t = String(s);
      } catch (e) { t = ''; }
      t = t.replace(/\s+/g, ' ').trim();
      if (t === last) return;
      last = t;
      try {
        if (t) TWNative.event('SELECTION ' + t.slice(0, 2000));
        else TWNative.event('SELECTION_CLEAR');
      } catch (e) {}
    }
    function onEvent() {
      if (timer) clearTimeout(timer);
      timer = setTimeout(report, 220);
    }
    try {
      document.addEventListener('selectionchange', onEvent, true);
      document.addEventListener('mouseup', onEvent, true);
      document.addEventListener('touchend', onEvent, true);
    } catch (e) {}
  })();


  /* ---- in-page translation plumbing -------------------------------------
     The app translates the strings (it has no CORS limits), the page only
     collects the text blocks and writes the results back. Node references are
     kept here so replacing text never depends on a selector round-trip. */
  TW.__trNodes = [];
  TW.textBlocks = function (maxBlocks) {
    maxBlocks = maxBlocks || 60;
    TW.__trNodes = [];
    var SEL = 'p,li,h1,h2,h3,h4,h5,h6,td,th,blockquote,figcaption,dd,dt,article>div,span';
    var nodes = document.querySelectorAll(SEL);
    var out = [], seen = {};
    for (var i = 0; i < nodes.length && out.length < maxBlocks; i++) {
      var e = nodes[i];
      if (!vis(e)) continue;
      var t = (e.innerText || '').replace(/\s+/g, ' ').trim();
      if (t.length < 4 || t.length > 1600) continue;
      if (seen[t]) continue;
      // only leaf-ish blocks, otherwise we would translate the same text twice
      var hasBlockChild = e.querySelector(SEL);
      if (hasBlockChild && (e.innerText || '').length > t.length * 2) continue;
      seen[t] = 1;
      TW.__trNodes.push(e);
      out.push({ i: TW.__trNodes.length - 1, text: t });
    }
    return out;
  };
  TW.applyBlocks = function (pairs) {
    var done = 0;
    for (var k = 0; k < pairs.length; k++) {
      var idx = pairs[k][0], txt = pairs[k][1];
      var e = TW.__trNodes[idx];
      if (!e || !txt) continue;
      try { e.textContent = txt; done++; } catch (err) {}
    }
    return { applied: done };
  };
  TW.markTranslated = function (on) {
    try {
      document.documentElement.setAttribute('data-tw-translated', on ? '1' : '0');
    } catch (e) {}
    return true;
  };

  /* Highlight a text phrase directly in the DOM with <mark data-tw-hl="1">. */
  TW.highlightText = function (phrase, color) {
    var target = String(phrase || '').trim();
    if (!target || target.length < 2) return { highlighted: 0 };
    var bg = color || 'rgba(250, 204, 21, 0.38)';
    var count = 0;
    try {
      var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
      var nodes = [];
      var cur;
      while ((cur = walker.nextNode()) && nodes.length < 400) {
        if (!cur.parentElement) continue;
        var tag = cur.parentElement.tagName;
        if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || cur.parentElement.getAttribute('data-tw-hl')) continue;
        if (cur.nodeValue && cur.nodeValue.indexOf(target) >= 0) nodes.push(cur);
      }
      for (var i = 0; i < nodes.length && count < 12; i++) {
        var tn = nodes[i];
        var val = tn.nodeValue;
        var idx = val.indexOf(target);
        if (idx < 0) continue;
        var frag = document.createDocumentFragment();
        if (idx > 0) frag.appendChild(document.createTextNode(val.slice(0, idx)));
        var mk = document.createElement('mark');
        mk.setAttribute('data-tw-hl', '1');
        mk.style.cssText = 'background:' + bg + ';color:inherit;padding:0 3px;border-radius:4px;';
        mk.textContent = target;
        frag.appendChild(mk);
        if (idx + target.length < val.length) frag.appendChild(document.createTextNode(val.slice(idx + target.length)));
        tn.parentNode.replaceChild(frag, tn);
        count++;
      }
    } catch (e) {}
    return { highlighted: count, text: target };
  };

  /* Inspect DOM element + link + image + selection at CSS coordinates (or active selection). */
  TW.contextAt = function (cx, cy) {
    var targetEl = null;
    if (typeof cx === 'number' && typeof cy === 'number') {
      targetEl = document.elementFromPoint(cx, cy);
    }
    var selText = '';
    try {
      var s = window.getSelection();
      if (s && s.rangeCount > 0) {
        selText = String(s).replace(/\s+/g, ' ').trim();
        if (!targetEl && s.anchorNode) {
          targetEl = s.anchorNode.nodeType === 1 ? s.anchorNode : s.anchorNode.parentElement;
        }
      }
    } catch (e) {}
    if (!targetEl) targetEl = document.activeElement || document.body;
    var linkEl = targetEl && targetEl.closest ? targetEl.closest('a[href]') : null;
    var imgEl = targetEl && targetEl.tagName === 'IMG' ? targetEl : (targetEl && targetEl.querySelector ? targetEl.querySelector('img[src]') : null);
    var tableEl = targetEl && targetEl.closest ? targetEl.closest('table') : null;
    var r = targetEl && targetEl.getBoundingClientRect ? targetEl.getBoundingClientRect() : { left: 0, top: 0, width: 0, height: 0 };
    return {
      url: location.href,
      title: document.title || '',
      sel: targetEl ? uniqSel(targetEl) : 'body',
      tag: targetEl ? targetEl.tagName.toLowerCase() : 'body',
      text: txt(targetEl).slice(0, 600),
      html: targetEl ? String(targetEl.outerHTML || '').slice(0, 1200) : '',
      href: linkEl ? (linkEl.href || linkEl.getAttribute('href') || '') : '',
      src: imgEl ? (imgEl.currentSrc || imgEl.src || '') : '',
      isLink: !!linkEl,
      isImage: !!imgEl,
      hasTable: !!tableEl,
      selection: selText.slice(0, 1500),
      x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width), h: Math.round(r.height)
    };
  };

  /* Interactive DOM Element Picker overlay for selecting, hiding, inspecting, or turning an element into a Site Recipe. */
  TW.pickMode = function (on) {
    var BOX_ID = '__tw_picker_box', BANNER_ID = '__tw_picker_banner';
    function cleanup() {
      var bx = document.getElementById(BOX_ID); if (bx && bx.parentNode) bx.parentNode.removeChild(bx);
      var bn = document.getElementById(BANNER_ID); if (bn && bn.parentNode) bn.parentNode.removeChild(bn);
      if (window.__twPickMove) document.removeEventListener('pointermove', window.__twPickMove, true);
      if (window.__twPickTap) document.removeEventListener('click', window.__twPickTap, true);
      window.__twPickOn = false;
    }
    if (!on) { cleanup(); return { picking: false }; }
    cleanup();
    window.__twPickOn = true;
    var box = document.createElement('div');
    box.id = BOX_ID;
    box.style.cssText = 'position:fixed;pointer-events:none;border:2px solid #0A84FF;background:rgba(10,132,255,0.14);border-radius:6px;z-index:2147483646;transition:all 80ms ease;display:none';
    var banner = document.createElement('div');
    banner.id = BANNER_ID;
    banner.style.cssText = 'position:fixed;top:10px;left:50%;transform:translateX(-50%);z-index:2147483647;background:#0f172a;color:#fff;padding:7px 14px;border-radius:999px;font:600 12px system-ui,sans-serif;border:1px solid rgba(255,255,255,0.22);box-shadow:0 8px 24px rgba(0,0,0,0.4)';
    banner.textContent = 'Element Picker ON — Tap any element to inspect / hide / make API';
    document.body.appendChild(box);
    document.body.appendChild(banner);
    function highlightEl(target) {
      if (!target || target.id === BOX_ID || target.id === BANNER_ID) return;
      var r = target.getBoundingClientRect();
      box.style.display = 'block';
      box.style.left = r.left + 'px';
      box.style.top = r.top + 'px';
      box.style.width = Math.max(4, r.width) + 'px';
      box.style.height = Math.max(4, r.height) + 'px';
    }
    window.__twPickMove = function (ev) {
      if (!window.__twPickOn) return;
      var t = document.elementFromPoint(ev.clientX, ev.clientY);
      if (t) highlightEl(t);
    };
    window.__twPickTap = function (ev) {
      if (!window.__twPickOn) return;
      var t = document.elementFromPoint(ev.clientX, ev.clientY);
      if (!t || t.id === BANNER_ID) { cleanup(); return; }
      ev.preventDefault();
      ev.stopPropagation();
      ev.stopImmediatePropagation();
      var info = TW.contextAt(ev.clientX, ev.clientY);
      cleanup();
      try { TWNative.event('PICKED ' + JSON.stringify(info)); } catch (e) {}
    };
    document.addEventListener('pointermove', window.__twPickMove, true);
    document.addEventListener('click', window.__twPickTap, true);
    return { picking: true };
  };

  /* Extract structured fields from the DOM according to a Site Recipe. */
  TW.extractByRecipe = function (selector, regexStr, limit) {
    limit = limit || 40;
    var items = [];
    var sel = String(selector || '').trim() || 'h1,h2,h3,p,tr,li';
    var re = null;
    if (regexStr) { try { re = new RegExp(regexStr); } catch (e) { re = null; } }
    var els = document.querySelectorAll(sel);
    for (var i = 0; i < els.length && items.length < limit; i++) {
      var e = els[i];
      var text = txt(e);
      if (!text) continue;
      var matchVal = text;
      if (re) {
        var m = text.match(re);
        if (!m) continue;
        matchVal = m[1] || m[0];
      }
      var href = e.href || (e.querySelector && e.querySelector('a[href]') ? e.querySelector('a[href]').href : '');
      items.push({ index: items.length, text: matchVal.slice(0, 800), raw: text.slice(0, 800), href: href || '', sel: uniqSel(e) });
    }
    var md = items.map(function (it, idx) { return (idx + 1) + '. ' + it.text + (it.href ? ' (' + it.href + ')' : ''); }).join('\n');
    var csv = 'index,text,href\n' + items.map(function (it) {
      return it.index + ',"' + it.text.replace(/"/g, '""') + '","' + (it.href || '').replace(/"/g, '""') + '"';
    }).join('\n');
    var ndjson = items.map(function (it) { return JSON.stringify(it); }).join('\n');
    return { url: location.href, title: document.title || '', selector: sel, count: items.length, items: items, markdown: md, csv: csv, ndjson: ndjson };
  };

  /* Unified AI Web Chat Adapter: detects prompt box & submit across ChatGPT, Claude, Gemini, DeepSeek, Perplexity, Grok. */
  TW.unifiedAiAsk = function (promptText, autoSubmit) {
    var text = String(promptText || '');
    if (!text) return { ok: false, error: 'empty prompt' };
    var cands = [
      'textarea#prompt-textarea', '#prompt-textarea[contenteditable="true"]',
      'div[contenteditable="true"][role="textbox"]', 'div[contenteditable="true"].ProseMirror',
      'rich-textarea div[contenteditable="true"]', 'textarea[placeholder*="Ask"]',
      'textarea[placeholder*="Message"]', 'textarea[placeholder*="پیام"]',
      'textarea:not([disabled])', '[contenteditable="true"]'
    ];
    var box = null;
    for (var i = 0; i < cands.length; i++) {
      var found = document.querySelectorAll(cands[i]);
      for (var j = 0; j < found.length; j++) {
        if (vis(found[j])) { box = found[j]; break; }
      }
      if (box) break;
    }
    if (!box) return { ok: false, error: 'ai prompt box not found on page' };
    TW.type(box, text);
    var submitted = false;
    if (autoSubmit !== false) {
      var btns = [
        'button[data-testid="send-button"]', 'button[aria-label*="Send"]',
        'button[aria-label*="ارسال"]', 'button[type="submit"]',
        'button.send-button', '[role="button"][aria-label*="Send"]'
      ];
      for (var k = 0; k < btns.length; k++) {
        var b = document.querySelector(btns[k]);
        if (b && vis(b) && !b.disabled) { TW.click(b); submitted = true; break; }
      }
      if (!submitted) { TW.press('Enter'); submitted = true; }
    }
    return { ok: true, host: location.hostname, selector: uniqSel(box), submitted: submitted };
  };

  TW.unifiedAiRead = function () {
    var replySels = [
      '[data-message-author-role="assistant"]', '.font-claude-response',
      'model-response', '.ds-markdown', '.prose', '[class*="assistant"]', '[class*="response"]'
    ];
    var msgs = [];
    for (var i = 0; i < replySels.length; i++) {
      var list = document.querySelectorAll(replySels[i]);
      if (list.length > 0) {
        for (var j = 0; j < list.length; j++) {
          var t = txt(list[j]);
          if (t && t.length > 4) msgs.push(t.slice(0, 6000));
        }
        if (msgs.length > 0) break;
      }
    }
    return { host: location.hostname, count: msgs.length, latest: msgs.length ? msgs[msgs.length - 1] : '' };
  };

  window.TW = TW;
  if (window.__twHideTw) {
    try { Object.defineProperty(window, 'TW', { value: TW, enumerable: false, configurable: true, writable: true }); } catch (e) {}
  }
  try { TWNative.event('agent injected ' + location.href.slice(0, 120)); } catch (e) {}
})();