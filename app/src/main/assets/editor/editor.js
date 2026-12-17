// The rich text editor for BookStack's HTML pages. Blocks keep their id (bkmrk-...), because
// links like /link/5#bkmrk-... point at them; a block split by Enter gives up its copy of the id.
(function () {
  var ed = document.getElementById('editor');
  var bridge = window.TabulisEditor;
  var CALLOUTS = ['info', 'success', 'warning', 'danger'];
  var BLOCKS = /^(P|H[1-6]|PRE|BLOCKQUOTE|LI|DIV|DETAILS|SUMMARY|TABLE|UL|OL)$/;
  var history = [ed.innerHTML];
  var at = 0;
  var timer = null;

  document.execCommand('defaultParagraphSeparator', false, 'p');

  function sel() { return window.getSelection(); }

  function blockOf(node) {
    while (node && node !== ed) {
      if (node.nodeType === 1 && BLOCKS.test(node.tagName)) return node;
      node = node.parentNode;
    }
    return null;
  }

  function topBlock(node) {
    while (node && node.parentNode && node.parentNode !== ed) node = node.parentNode;
    return node && node !== ed ? node : null;
  }

  function clean() {
    var c = ed.cloneNode(true);
    var seen = {};
    c.querySelectorAll('[id]').forEach(function (e) {
      if (seen[e.id]) e.removeAttribute('id'); else seen[e.id] = true;
    });
    c.querySelectorAll('[style=""]').forEach(function (e) { e.removeAttribute('style'); });
    c.querySelectorAll('span').forEach(function (e) {
      if (!e.attributes.length) e.replaceWith.apply(e, Array.prototype.slice.call(e.childNodes));
    });
    // The zero-width spaces only let the caret leave a fresh <code> or <a>.
    return c.innerHTML.replace(/\u200B/g, '');
  }

  function record() {
    var html = ed.innerHTML;
    if (history[at] === html) return;
    history = history.slice(0, at + 1);
    history.push(html);
    // Whole-document snapshots; a long page times 100 would strain the renderer.
    if (history.length > 30) history.shift();
    at = history.length - 1;
  }

  function changed() {
    clearTimeout(timer);
    timer = setTimeout(function () {
      record();
      bridge.onChange(clean());
      state();
    }, 300);
  }

  function state() {
    var s = [];
    ['bold', 'italic', 'underline', 'strikeThrough', 'insertUnorderedList', 'insertOrderedList'].forEach(function (c) {
      try { if (document.queryCommandState(c)) s.push(c); } catch (e) {}
    });
    var b = blockOf(sel().anchorNode);
    if (b) {
      s.push('block:' + b.tagName.toLowerCase());
      if (b.classList.contains('callout')) s.push('callout');
    }
    var n = sel().anchorNode;
    while (n && n !== ed) {
      if (n.nodeType === 1 && n.tagName === 'CODE') s.push('code');
      if (n.nodeType === 1 && n.tagName === 'A') s.push('link');
      n = n.parentNode;
    }
    s.push('undo:' + (at > 0), 'redo:' + (at < history.length - 1));
    bridge.onState(JSON.stringify(s));
  }

  function caretInto(node, atEnd) {
    var r = document.createRange();
    r.selectNodeContents(node);
    r.collapse(!atEnd);
    sel().removeAllRanges();
    sel().addRange(r);
  }

  // Swaps a block's tag and keeps its attributes (the id above all).
  function retag(b, tag) {
    var n = document.createElement(tag);
    Array.prototype.forEach.call(b.attributes, function (a) { n.setAttribute(a.name, a.value); });
    while (b.firstChild) n.appendChild(b.firstChild);
    b.replaceWith(n);
    caretInto(n, true);
    return n;
  }

  function currentBlock() {
    var b = blockOf(sel().anchorNode);
    if (!b) {
      document.execCommand('formatBlock', false, 'p');
      b = blockOf(sel().anchorNode);
    }
    return b;
  }

  function insertHtml(html) {
    ed.focus();
    document.execCommand('insertHTML', false, html);
    changed();
  }

  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  ed.addEventListener('input', changed);
  ed.addEventListener('keydown', function (e) {
    // Enter at the end of a heading goes on with a paragraph, as in BookStack.
    if (e.key === 'Enter') setTimeout(function () {
      var b = blockOf(sel().anchorNode);
      if (b && /^H[1-6]$/.test(b.tagName) && !b.textContent.trim()) retag(b, 'p').removeAttribute('id');
    }, 0);
  });
  document.addEventListener('selectionchange', state);
  ed.addEventListener('click', function (e) {
    // Links are edited, not followed.
    if (e.target.closest('a')) e.preventDefault();
  });

  window.tb = {
    exec: function (cmd) {
      ed.focus();
      document.execCommand(cmd, false, null);
      changed();
    },
    heading: function () {
      ed.focus();
      var b = currentBlock();
      if (!b) return;
      var next = { P: 'H2', H2: 'H3', H3: 'H4', H4: 'P' }[b.tagName] || 'H2';
      retag(b.tagName === 'LI' ? topBlock(b) : b, next);
      changed();
    },
    quote: function () {
      ed.focus();
      var b = currentBlock();
      if (!b) return;
      if (b.tagName === 'BLOCKQUOTE' || (b.parentNode && b.parentNode.tagName === 'BLOCKQUOTE')) {
        var q = b.tagName === 'BLOCKQUOTE' ? b : b.parentNode;
        while (q.firstChild) q.parentNode.insertBefore(q.firstChild, q);
        q.remove();
      } else {
        var bq = document.createElement('blockquote');
        b.replaceWith(bq);
        bq.appendChild(b.tagName === 'P' ? b : retag(b, 'p'));
        caretInto(bq, true);
      }
      changed();
    },
    callout: function () {
      ed.focus();
      var b = currentBlock();
      if (!b) return;
      if (b.tagName !== 'P') b = retag(b, 'p');
      var cur = null;
      CALLOUTS.forEach(function (t) { if (b.classList.contains(t)) cur = t; });
      CALLOUTS.forEach(function (t) { b.classList.remove(t); });
      if (!b.classList.contains('callout')) {
        b.classList.add('callout', 'info');
      } else {
        var i = CALLOUTS.indexOf(cur);
        if (i < 0 || i === CALLOUTS.length - 1) {
          b.classList.remove('callout');
          if (!b.className) b.removeAttribute('class');
        } else {
          b.classList.add(CALLOUTS[i + 1]);
        }
      }
      changed();
    },
    code: function () {
      ed.focus();
      var r = sel().rangeCount ? sel().getRangeAt(0) : null;
      if (!r) return;
      var n = r.commonAncestorContainer;
      while (n && n !== ed && !(n.nodeType === 1 && n.tagName === 'CODE')) n = n.parentNode;
      if (n && n !== ed) {
        n.replaceWith(document.createTextNode(n.textContent));
      } else {
        var text = r.toString() || 'code';
        insertHtml('<code>' + esc(text) + '</code>&#8203;');
        return;
      }
      changed();
    },
    codeBlock: function () {
      ed.focus();
      var b = currentBlock();
      if (!b) return;
      if (b.tagName === 'PRE') {
        var p = document.createElement('p');
        p.textContent = b.textContent;
        b.replaceWith(p);
        caretInto(p, true);
      } else {
        var pre = document.createElement('pre');
        var code = document.createElement('code');
        code.textContent = b.textContent;
        pre.appendChild(code);
        if (b.id) pre.id = b.id;
        b.replaceWith(pre);
        caretInto(code, true);
      }
      changed();
    },
    hr: function () { insertHtml('<hr><p><br></p>'); },
    table: function (h1, h2) {
      insertHtml('<table><thead><tr><th>' + esc(h1) + '</th><th>' + esc(h2) + '</th></tr></thead><tbody><tr><td><br></td><td><br></td></tr></tbody></table><p><br></p>');
    },
    details: function (summary) {
      insertHtml('<details open><summary>' + esc(summary) + '</summary><p><br></p></details><p><br></p>');
    },
    image: function (src, alt) {
      insertHtml('<p><img src="' + esc(src) + '" alt="' + esc(alt) + '"></p>');
    },
    link: function (url, text) {
      ed.focus();
      if (sel().toString()) {
        document.execCommand('createLink', false, url);
        changed();
      } else {
        insertHtml('<a href="' + esc(url) + '">' + esc(text) + '</a>&#8203;');
      }
    },
    unlink: function () { tb.exec('unlink'); },
    undo: function () {
      clearTimeout(timer);
      record();
      if (at === 0) return;
      at--;
      ed.innerHTML = history[at];
      caretInto(ed, true);
      bridge.onChange(clean());
      state();
    },
    redo: function () {
      if (at >= history.length - 1) return;
      at++;
      ed.innerHTML = history[at];
      caretInto(ed, true);
      bridge.onChange(clean());
      state();
    },
    html: function () {
      record();
      return clean();
    },
    focus: function () { ed.focus(); }
  };
  state();
})();
