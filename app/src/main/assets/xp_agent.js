(function () {
  'use strict';
  var VER = 4;
  if (window.__xpa && window.__xpa.v === VER) return;

  var S = { els: [null], lastMut: Date.now(), hlTimer: 0 };

  // ---- DOM 变化观察：用于判断页面是否“安静下来” ----
  try {
    new MutationObserver(function (recs) {
      for (var i = 0; i < recs.length; i++) {
        var r = recs[i];
        var n = (r.addedNodes && r.addedNodes[0]) || (r.removedNodes && r.removedNodes[0]);
        if (n && n.id === '__xpa_hl') continue;
        if (r.target && r.target.id === '__xpa_hl') continue;
        S.lastMut = Date.now();
        return;
      }
    }).observe(document, { subtree: true, childList: true, characterData: true });
  } catch (e) {}

  function txt(s, n) {
    s = (s == null ? '' : String(s)).replace(/\s+/g, ' ').trim();
    return s.length > n ? s.slice(0, n - 1) + '…' : s;
  }

  var SEL = 'a[href],button,input:not([type=hidden]),textarea,select,summary,' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=menuitemradio],[role=menuitemcheckbox],' +
    '[role=option],[role=checkbox],[role=radio],[role=switch],[role=combobox],[role=textbox],' +
    '[role=searchbox],[role=treeitem],[contenteditable=""],[contenteditable="true"],' +
    '[contenteditable="plaintext-only"],[onclick],[tabindex]:not([tabindex="-1"])';
  var NATIVE = 'a[href],button,input,select,textarea';

  function kindOf(el) {
    var t = el.tagName.toLowerCase();
    if (t === 'a') return 'link';
    if (t === 'button' || t === 'summary') return 'button';
    if (t === 'select') return 'select';
    if (t === 'textarea') return 'textarea';
    if (t === 'input') {
      var ty = (el.type || 'text').toLowerCase();
      if (ty === 'button' || ty === 'submit' || ty === 'reset' || ty === 'image') return 'button';
      if (ty === 'checkbox' || ty === 'radio') return ty;
      return 'input:' + ty;
    }
    if (el.isContentEditable) return 'textbox';
    var r = el.getAttribute('role');
    return r ? r : 'clickable';
  }

  function nameOf(el) {
    var a = el.getAttribute('aria-label');
    if (a) return a;
    var lb = el.getAttribute('aria-labelledby');
    if (lb) {
      var n = document.getElementById(lb.split(' ')[0]);
      if (n) return n.textContent;
    }
    if (el.labels && el.labels.length) return el.labels[0].textContent;
    var t = el.tagName.toLowerCase();
    if (t === 'input') {
      var ty = (el.type || '').toLowerCase();
      if (ty === 'button' || ty === 'submit' || ty === 'reset') return el.value;
      return el.placeholder || el.title || el.name || '';
    }
    if (t === 'textarea') return el.placeholder || el.title || el.name || '';
    if (t === 'select') return el.title || el.name || '';
    var s = el.innerText || el.textContent || '';
    if (!String(s).trim()) {
      var img = el.querySelector && el.querySelector('img[alt]');
      if (img) s = img.getAttribute('alt');
      else if (el.querySelector && el.querySelector('svg title')) s = el.querySelector('svg title').textContent;
    }
    return s || el.title || el.getAttribute('placeholder') || el.getAttribute('data-tooltip') || '';
  }

  function gather(root, out, depth, ox, oy) {
    var list;
    try { list = root.querySelectorAll(SEL); } catch (e) { return; }
    for (var i = 0; i < list.length; i++) out.push({ el: list[i], ox: ox, oy: oy });
    var all;
    try { all = root.querySelectorAll('*'); } catch (e) { all = []; }
    if (all.length < 15000) {
      for (var j = 0; j < all.length; j++) {
        if (all[j].shadowRoot) gather(all[j].shadowRoot, out, depth, ox, oy);
      }
    }
    if (depth < 2) {
      var frames;
      try { frames = root.querySelectorAll('iframe'); } catch (e) { frames = []; }
      for (var k = 0; k < frames.length; k++) {
        try {
          var d = frames[k].contentDocument;
          if (d) {
            var fr = frames[k].getBoundingClientRect();
            gather(d, out, depth + 1, ox + fr.left, oy + fr.top);
          }
        } catch (e) {}
      }
    }
  }

  function visibleRect(el, ox, oy) {
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return null;
    var cs;
    try { cs = getComputedStyle(el); } catch (e) { return null; }
    if (cs.visibility === 'hidden' || cs.display === 'none' || +cs.opacity === 0) return null;
    return { l: r.left + ox, t: r.top + oy, w: r.width, h: r.height };
  }

  function covered(el, r, ox, oy) {
    if (ox || oy) return false;
    try {
      var rootNode = el.getRootNode();
      var host = (rootNode && rootNode.elementFromPoint) ? rootNode : document;
      var hit = host.elementFromPoint(r.l + r.w / 2, r.t + r.h / 2);
      if (!hit) return false;
      return !(hit === el || el.contains(hit) || hit.contains(el));
    } catch (e) { return false; }
  }

  function scrollerFor(el) {
    var n = el;
    while (n && n !== document.body && n !== document.documentElement) {
      try {
        var cs = getComputedStyle(n);
        if ((cs.overflowY === 'auto' || cs.overflowY === 'scroll') && n.scrollHeight > n.clientHeight + 20) return n;
      } catch (e) {}
      n = n.parentElement;
    }
    return document.scrollingElement || document.documentElement;
  }

  function mainScroller() {
    var de = document.scrollingElement || document.documentElement;
    if (de.scrollHeight > window.innerHeight + 20) return de;
    var el = document.elementFromPoint(window.innerWidth / 2, window.innerHeight / 2);
    var sc = el ? scrollerFor(el) : de;
    return sc || de;
  }

  function snapshot() {
    var raw = [];
    gather(document, raw, 0, 0, 0);
    var vh = window.innerHeight, vw = window.innerWidth;
    var entries = [], above = 0, below = 0, seen = [];
    for (var i = 0; i < raw.length; i++) {
      var el = raw[i].el;
      if (seen.indexOf(el) >= 0) continue;
      seen.push(el);
      var r = visibleRect(el, raw[i].ox, raw[i].oy);
      if (!r) continue;
      var kind = kindOf(el);
      // 只有 onclick/tabindex 的容器，如果里面已有原生控件，就不重复列出
      if (kind === 'clickable' && el.querySelector && el.querySelector(NATIVE)) continue;
      if (r.t + r.h < 0) { above++; continue; }
      if (r.t > vh) { below++; continue; }
      if (r.l + r.w < 0 || r.l > vw) continue;
      if (covered(el, r, raw[i].ox, raw[i].oy)) continue;
      entries.push({ el: el, kind: kind, r: r });
    }
    S.els = [null];
    var elements = [];
    var focus = 0;
    var active = document.activeElement;
    var max = Math.min(entries.length, 90);
    for (var k = 0; k < max; k++) {
      var e = entries[k], id = k + 1, node = e.el;
      S.els.push(node);
      var name = txt(nameOf(node), 50);
      var line = '[' + id + '] ' + e.kind + (name ? ' "' + name + '"' : '');
      var pw = false;
      var tag = node.tagName.toLowerCase();
      if (tag === 'input' || tag === 'textarea') {
        var ty = (node.type || '').toLowerCase();
        if (ty === 'password') { pw = true; line += ' (已填写:' + (node.value ? '是' : '否') + ')'; }
        else if (ty === 'checkbox' || ty === 'radio') line += node.checked ? ' [已选中]' : ' [未选中]';
        else if (node.value) line += ' 值="' + txt(node.value, 30) + '"';
      } else if (node.isContentEditable && tag !== 'body') {
        var cv = txt(node.textContent, 30);
        if (cv) line += ' 内容="' + cv + '"';
      } else if (tag === 'select') {
        var so = node.options && node.options[node.selectedIndex];
        var opts = [];
        for (var oi = 0; oi < node.options.length && oi < 8; oi++) opts.push(txt(node.options[oi].text, 16));
        line += ' 当前="' + (so ? txt(so.text, 20) : '') + '" 选项=[' + opts.join('|') + ']';
      } else if (tag === 'a') {
        var href = node.getAttribute('href') || '';
        if (href && href.charAt(0) !== '#' && href.indexOf('javascript:') !== 0) line += ' → ' + txt(href, 60);
      }
      if (node.disabled || node.getAttribute('aria-disabled') === 'true') line += ' [禁用]';
      var ex = node.getAttribute('aria-expanded');
      if (ex === 'true') line += ' [已展开]'; else if (ex === 'false') line += ' [已折叠]';
      if (node.getAttribute('aria-selected') === 'true' || node.getAttribute('aria-pressed') === 'true') line += ' [已选中]';
      if (active && (node === active || node.contains(active))) { focus = id; line += ' [焦点]'; }
      elements.push({ id: id, kind: e.kind, name: name, line: line, pw: pw });
    }
    var hidden = entries.length - max;
    var body = document.body;
    var full = body ? (body.innerText || '') : '';
    full = full.replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
    var text = full;
    if (full.length > 4200) text = full.slice(0, 2600) + '\n…（中间省略）…\n' + full.slice(full.length - 1400);
    var sc = mainScroller();
    var ch = (sc === (document.scrollingElement || document.documentElement)) ? vh : sc.clientHeight;
    var dialog = !!document.querySelector('[role=dialog],[aria-modal=true],dialog[open]');
    return {
      url: location.href,
      title: document.title || '',
      ready: document.readyState,
      scrollY: Math.round(sc.scrollTop),
      scrollMax: Math.max(0, Math.round(sc.scrollHeight - ch)),
      above: above, below: below, hidden: hidden > 0 ? hidden : 0,
      dialog: dialog, focus: focus,
      text: text, elements: elements
    };
  }

  function getEl(a) {
    var id = parseInt(a.id, 10);
    var el = (id > 0) ? S.els[id] : null;
    if (!el || !el.isConnected) return null;
    return el;
  }
  function missing(a) {
    return { ok: false, msg: '元素 [' + a.id + '] 不存在或页面已变化，请根据最新快照重新选择' };
  }

  function highlight(el, label) {
    try {
      var r = el.getBoundingClientRect();
      var host = document.getElementById('__xpa_hl');
      if (!host) {
        host = document.createElement('div');
        host.id = '__xpa_hl';
        host.style.cssText = 'all:initial;position:fixed;left:0;top:0;width:0;height:0;z-index:2147483647;pointer-events:none';
        (document.documentElement || document.body).appendChild(host);
      }
      host.textContent = '';
      var box = document.createElement('div');
      box.style.cssText = 'position:fixed;box-sizing:border-box;pointer-events:none;border:2px solid #8b5cf6;border-radius:8px;' +
        'box-shadow:0 0 0 4px rgba(139,92,246,.25),0 0 18px rgba(139,92,246,.6);' +
        'left:' + (r.left - 3) + 'px;top:' + (r.top - 3) + 'px;width:' + (r.width + 6) + 'px;height:' + (r.height + 6) + 'px';
      var tag = document.createElement('div');
      tag.textContent = 'AI · ' + label;
      var ty = r.top - 26;
      if (ty < 2) ty = r.bottom + 6;
      tag.style.cssText = 'position:fixed;pointer-events:none;background:#8b5cf6;color:#fff;font:600 12px/1 sans-serif;' +
        'padding:5px 9px;border-radius:7px;white-space:nowrap;left:' + Math.max(4, r.left) + 'px;top:' + ty + 'px';
      host.appendChild(box);
      host.appendChild(tag);
      clearTimeout(S.hlTimer);
      S.hlTimer = setTimeout(clearHl, 1600);
    } catch (e) {}
  }
  function clearHl() {
    try {
      var h = document.getElementById('__xpa_hl');
      if (h && h.parentNode) h.parentNode.removeChild(h);
    } catch (e) {}
  }

  function fireMouse(el, type, x, y) {
    try {
      var C = (type.indexOf('pointer') === 0 && window.PointerEvent) ? PointerEvent : MouseEvent;
      el.dispatchEvent(new C(type, {
        bubbles: true, cancelable: true, composed: true, view: window,
        clientX: x, clientY: y, button: 0, buttons: type.slice(-4) === 'down' ? 1 : 0,
        pointerId: 1, pointerType: 'mouse', isPrimary: true
      }));
    } catch (e) {}
  }

  function doClick(a) {
    var el = getEl(a);
    if (!el) return missing(a);
    try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
    var r = el.getBoundingClientRect();
    var x = r.left + r.width / 2, y = r.top + r.height / 2;
    highlight(el, '点击 ' + txt(nameOf(el), 14));
    if (el.disabled || el.getAttribute('aria-disabled') === 'true') {
      return { ok: false, msg: '元素 [' + a.id + '] 处于禁用状态' };
    }
    try { el.focus({ preventScroll: true }); } catch (e) {}
    fireMouse(el, 'pointerover', x, y);
    fireMouse(el, 'mouseover', x, y);
    fireMouse(el, 'pointerdown', x, y);
    fireMouse(el, 'mousedown', x, y);
    fireMouse(el, 'pointerup', x, y);
    fireMouse(el, 'mouseup', x, y);
    el.click();
    return { ok: true, msg: '已点击 [' + a.id + ']' };
  }

  function key(el, k, code, kc) {
    var types = ['keydown', 'keypress', 'keyup'];
    for (var i = 0; i < types.length; i++) {
      try {
        el.dispatchEvent(new KeyboardEvent(types[i], {
          key: k, code: code, keyCode: kc, which: kc, bubbles: true, cancelable: true, composed: true
        }));
      } catch (e) {}
    }
  }
  var KEYS = {
    Enter: ['Enter', 13], Escape: ['Escape', 27], Tab: ['Tab', 9], Backspace: ['Backspace', 8],
    ArrowDown: ['ArrowDown', 40], ArrowUp: ['ArrowUp', 38], ArrowLeft: ['ArrowLeft', 37], ArrowRight: ['ArrowRight', 39],
    Space: ['Space', 32]
  };

  function pressEnter(el) {
    key(el, 'Enter', 'Enter', 13);
    var f = el.form;
    if (f && el.tagName !== 'TEXTAREA') {
      try { if (f.requestSubmit) f.requestSubmit(); else f.submit(); } catch (e) {}
    }
  }

  function doType(a) {
    var el = getEl(a);
    if (!el) return missing(a);
    var text = a.text == null ? '' : String(a.text);
    try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
    highlight(el, '输入 ' + txt(text, 12));
    try { el.focus({ preventScroll: true }); } catch (e) {}
    var tag = el.tagName.toLowerCase();
    if (tag === 'input' || tag === 'textarea') {
      var proto = tag === 'textarea' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      var d = Object.getOwnPropertyDescriptor(proto, 'value');
      var setter = d && d.set;
      var clear = a.clear !== false;
      var next = clear ? text : (el.value || '') + text;
      if (setter) setter.call(el, next); else el.value = next;
      try { el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: text })); }
      catch (e) { el.dispatchEvent(new Event('input', { bubbles: true })); }
      el.dispatchEvent(new Event('change', { bubbles: true }));
    } else if (el.isContentEditable) {
      var ok = false;
      try {
        if (a.clear !== false) document.execCommand('selectAll', false, null);
        ok = document.execCommand('insertText', false, text);
      } catch (e) {}
      if (!ok) {
        el.textContent = (a.clear !== false ? '' : (el.textContent || '')) + text;
        try { el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: text })); }
        catch (e) { el.dispatchEvent(new Event('input', { bubbles: true })); }
      }
    } else {
      return { ok: false, msg: '元素 [' + a.id + '] 不是输入框，请改用 click' };
    }
    if (a.enter) pressEnter(el);
    return { ok: true, msg: '已输入到 [' + a.id + ']' + (a.enter ? ' 并按下回车' : '') };
  }

  function doSelect(a) {
    var el = getEl(a);
    if (!el) return missing(a);
    if (el.tagName.toLowerCase() !== 'select') {
      return { ok: false, msg: '[' + a.id + '] 不是原生下拉框，请先 click 展开，再 click 选项' };
    }
    var v = String(a.value == null ? '' : a.value);
    var hit = -1;
    for (var i = 0; i < el.options.length; i++) {
      var o = el.options[i];
      if (o.value === v || o.text.trim() === v) { hit = i; break; }
    }
    if (hit < 0) {
      for (var j = 0; j < el.options.length; j++) {
        if (el.options[j].text.indexOf(v) >= 0) { hit = j; break; }
      }
    }
    if (hit < 0) return { ok: false, msg: '没有找到选项 "' + v + '"' };
    highlight(el, '选择 ' + txt(v, 12));
    el.selectedIndex = hit;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return { ok: true, msg: '已选择 ' + txt(el.options[hit].text, 30) };
  }

  function doPress(a) {
    var name = String(a.key || 'Enter');
    var def = KEYS[name];
    if (!def) return { ok: false, msg: '不支持的按键 ' + name };
    var el = document.activeElement || document.body;
    if (name === 'Enter') pressEnter(el); else key(el, def[0] === 'Space' ? ' ' : name, def[0], def[1]);
    return { ok: true, msg: '已按下 ' + name };
  }

  function doScroll(a) {
    var base = a.id ? getEl(a) : null;
    if (a.id && !base) return missing(a);
    var sc = base ? scrollerFor(base) : mainScroller();
    var isDoc = sc === (document.scrollingElement || document.documentElement);
    var h = isDoc ? window.innerHeight : sc.clientHeight;
    var before = sc.scrollTop;
    var dir = a.direction || 'down';
    var to;
    if (dir === 'top') to = 0;
    else if (dir === 'bottom') to = sc.scrollHeight;
    else if (dir === 'up') to = before - h * 0.8;
    else to = before + h * 0.8;
    try { sc.scrollTo({ top: to, behavior: 'instant' }); } catch (e) { sc.scrollTop = to; }
    var max = Math.max(0, Math.round(sc.scrollHeight - h));
    var moved = Math.abs(sc.scrollTop - before) > 1;
    return {
      ok: true,
      msg: moved ? ('已滚动(' + dir + ')，位置 ' + Math.round(sc.scrollTop) + '/' + max)
                 : ('没有滚动：已经到' + (dir === 'up' || dir === 'top' ? '顶部' : '底部') + '了')
    };
  }

  function doRead(a) {
    var el = a.id ? getEl(a) : (document.body || document.documentElement);
    if (a.id && !el) return missing(a);
    if (a.id) highlight(el, '读取');
    var t = String(el.innerText || el.textContent || '').replace(/[ \t]+/g, ' ').replace(/\n{3,}/g, '\n\n').trim();
    if (t.length > 5000) t = t.slice(0, 5000) + '\n…（已截断）';
    return { ok: true, msg: t || '（该元素没有文字）' };
  }

  function act(a) {
    try {
      switch (a.type) {
        case 'click': return doClick(a);
        case 'type': return doType(a);
        case 'select': return doSelect(a);
        case 'press': return doPress(a);
        case 'scroll': return doScroll(a);
        case 'read': return doRead(a);
        default: return { ok: false, msg: '页面端不支持动作 ' + a.type };
      }
    } catch (e) {
      return { ok: false, msg: '执行异常：' + (e && e.message ? e.message : e) };
    }
  }

  function settle() {
    return { ready: document.readyState, quiet: Date.now() - S.lastMut, url: location.href };
  }

  var api = { v: VER, snapshot: snapshot, act: act, settle: settle, clear: clearHl };
  try { Object.defineProperty(window, '__xpa', { value: api, configurable: true, writable: true }); }
  catch (e) { window.__xpa = api; }
})();
