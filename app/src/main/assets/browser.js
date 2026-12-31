// VibeTV browser: runs in every page and frame before the page's own scripts (BrowserActivity adds it).
// It finds the next link for the remote's arrows, tells the launcher about the film, and closes advert windows.
// It talks to the launcher only through the vibetvPort object; what it says is used for display and playback alone.
(() => {
  'use strict';
  const port = window.vibetvPort;
  if (!port || port.onmessage) return;
  const id = Math.random().toString(36).slice(2);
  const top = window === window.top;
  const post = (message) => { message.id = id; port.postMessage(JSON.stringify(message)); };

  // ---- the pointer: one press goes to the next thing that can be pressed ------------------------------

  const TARGETS = 'a[href],button,input:not([type=hidden]),select,textarea,summary,video,iframe,label,[onclick],' +
    '[contenteditable=""],[contenteditable=true],[role=button],[role=link],[role=tab],[role=menuitem],[role=option],' +
    '[role=checkbox],[role=switch],[role=slider],[tabindex]:not([tabindex="-1"])';

  const clip = (r) => {
    const left = Math.max(0, r.left), up = Math.max(0, r.top);
    const right = Math.min(innerWidth, r.right), down = Math.min(innerHeight, r.bottom);
    return { left, top: up, right, bottom: down, width: right - left, height: down - up };
  };
  const inside = (outer, inner) => {
    for (let n = inner; n; n = n.parentNode || n.host) if (n === outer) return true;
    return false;
  };
  const hit = (x, y) => {
    let found = document.elementFromPoint(x, y);
    while (found && found.shadowRoot) {
      const deeper = found.shadowRoot.elementFromPoint(x, y);
      if (!deeper || deeper === found) break;
      found = deeper;
    }
    return found;
  };
  const collect = (root, out) => {
    for (const e of root.querySelectorAll(TARGETS)) out.push(e);
    for (const e of root.querySelectorAll('*')) if (e.shadowRoot) collect(e.shadowRoot, out);
    return out;
  };
  /** Where a press would really reach this element, or null while something covers it. */
  const spot = (e) => {
    const r = clip(e.getBoundingClientRect());
    if (r.width < 6 || r.height < 6) return null;
    for (const [fx, fy] of [[0.5, 0.5], [0.15, 0.5], [0.85, 0.5], [0.5, 0.2], [0.5, 0.8]]) {
      const x = r.left + r.width * fx, y = r.top + r.height * fy, h = hit(x, y);
      if (h && (inside(e, h) || (e.tagName === 'LABEL' && e.control === h)
        || (e.tagName === 'VIDEO' && !targetAt(x, y)))) return { x, y, r };
    }
    return null;
  };
  const targetAt = (x, y) => {
    for (let n = hit(x, y); n; n = n.parentNode || n.host) if (n.matches && n.matches(TARGETS)) return n;
    return null;
  };

  /** @param left the frame that has nothing more this way inside, so the way goes on from its edge */
  const jump = (dir, px, py, left) => {
    const now = left || targetAt(px, py);
    if (now && now.tagName === 'IFRAME' && !left) return { t: 'inside', frame: now };
    let from = { left: px, right: px, top: py, bottom: py };
    if (now) {
      const r = clip(now.getBoundingClientRect());
      if (left || (r.width < innerWidth * 0.7 && r.height < innerHeight * 0.5)) from = r;
    }
    const across = dir === 'left' || dir === 'right', sign = dir === 'left' || dir === 'up' ? -1 : 1;
    const view = across ? innerWidth : innerHeight;
    const found = [];
    for (const e of collect(document, [])) {
      if (e === now || e.disabled || (now && (inside(e, now) || inside(now, e)))) continue;
      const r = clip(e.getBoundingClientRect());
      if (r.width < 6 || r.height < 6) continue;
      if (r.width > innerWidth * 0.95 && r.height > innerHeight * 0.95) continue;   // a cover over the whole page
      const cx = (r.left + r.right) / 2, cy = (r.top + r.bottom) / 2;
      const ahead = across ? sign * (cx - (from.left + from.right) / 2) : sign * (cy - (from.top + from.bottom) / 2);
      if (ahead < 4) continue;
      const gap = across ? (sign > 0 ? r.left - from.right : from.left - r.right)
        : (sign > 0 ? r.top - from.bottom : from.top - r.bottom);
      const side = across ? Math.max(0, r.top - from.bottom, from.top - r.bottom)
        : Math.max(0, r.left - from.right, from.left - r.right);
      if (gap < -Math.min(across ? r.width : r.height, 40) / 2) continue;   // beside it, not ahead of it
      if (across && side > Math.max(24, gap)) continue;                      // Left and Right stay in their row
      const off = across ? Math.abs(cy - py) : Math.abs(cx - px);
      found.push({ e, gap, score: Math.max(0, gap) + side * 2 + off * 0.2 });
    }
    found.sort((a, b) => a.score - b.score);
    for (const c of found.slice(0, 40)) {
      if (!across && c.gap > view * 0.5) continue;   // far away: scroll first, so nothing between is missed
      let s = spot(c.e);
      if (!s) continue;
      // Near the edge: bring it further in, so that the next press sees what follows.
      // A player is brought in whole.
      const whole = c.e.getBoundingClientRect();
      const cut = /^(IFRAME|VIDEO)$/.test(c.e.tagName) && whole.height <= innerHeight
        && (whole.top < 0 || whole.bottom > innerHeight);
      if (!across && (cut || s.y < innerHeight * 0.12 || s.y > innerHeight * 0.85)) {
        c.e.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' });
        s = spot(c.e) || s;
      }
      return { t: 'at', x: s.x, y: s.y, l: s.r.left, u: s.r.top, r: s.r.right, b: s.r.bottom };
    }
    return { t: 'none', top: !canGoUp(px, py) };
  };

  /** Whether anything under the pointer can still scroll up; if not, Up opens the browser's own bar. */
  const canGoUp = (x, y) => {
    for (let n = hit(x, y); n; n = n.parentNode || n.host) {
      if (n.scrollTop > 0 && n !== document.body && n !== document.documentElement) {
        const flow = getComputedStyle(n).overflowY;
        if (flow === 'auto' || flow === 'scroll') return true;
      }
    }
    return scrollY > 1;
  };

  /**
   * One press of an arrow. way: its direction, the pointer in this frame, where this frame lies in the page (ox, oy), the
   * page's size, and the question the launcher waits on. A frame with the pointer in it answers for itself, through the
   * same script in there; when it has nothing more that way, the page it is in goes on (out).
   */
  const go = (way, left) => {
    const found = jump(way.dir, way.x, way.y, left);
    if (found.t === 'inside') {
      const r = found.frame.getBoundingClientRect();
      const x = r.left + found.frame.clientLeft, y = r.top + found.frame.clientTop;
      found.frame.contentWindow.postMessage({ vibetv: 'in', way: { ...way, x: way.x - x, y: way.y - y,
        ox: way.ox + x, oy: way.oy + y } }, '*');
      return;
    }
    if (found.t === 'none' && !top && !canScroll(way.dir)) {
      window.parent.postMessage({ vibetv: 'out', way }, '*');
      return;
    }
    if (found.t === 'at') {
      for (const k of ['x', 'l', 'r']) found[k] = (found[k] + way.ox) / way.w;
      for (const k of ['y', 'u', 'b']) found[k] = (found[k] + way.oy) / way.h;
    }
    if (!top) found.top = false;
    found.n = way.n;
    post(found);
  };
  const canScroll = (dir) => {
    const most = document.documentElement.scrollHeight - innerHeight;
    return dir === 'up' ? scrollY > 1 : dir === 'down' && scrollY < most - 1;
  };
  window.addEventListener('message', (event) => {
    const said = event.data;
    if (!said || !said.way || (said.vibetv !== 'in' && said.vibetv !== 'out')) return;
    event.stopImmediatePropagation();
    const way = said.way;
    if (said.vibetv === 'in') {
      if (event.source === window.parent) go(way);
      return;
    }
    const frame = [...document.querySelectorAll('iframe')].find((f) => f.contentWindow === event.source);
    if (!frame) return;
    const r = frame.getBoundingClientRect();
    const x = r.left + frame.clientLeft, y = r.top + frame.clientTop;
    go({ ...way, x: way.x + x, y: way.y + y, ox: way.ox - x, oy: way.oy - y }, frame);
  }, true);

  // ---- the film -------------------------------------------------------------------------------------

  let film = null, told = 0, filled = [];
  const area = (v) => {
    const r = v.getBoundingClientRect();
    return Math.max(0, r.width) * Math.max(0, r.height) / Math.max(1, innerWidth * innerHeight);
  };
  /** Not a small or silent looping preview. */
  const isFilm = (v) => area(v) >= 0.12 && !(v.muted && v.loop);
  const tell = () => {
    if (!film) return;
    told = Date.now();
    const length = film.duration;
    post({ t: 'v', p: !film.paused && !film.ended, c: film.currentTime || 0, d: isFinite(length) && length > 0 ? length : 0,
      e: film.ended });
  };
  const choose = (v) => {
    if (v === film) return true;
    if (!isFilm(v)) return false;
    if (film && film.isConnected && !film.paused && area(film) > area(v)) return false;
    film = v;
    return true;
  };

  /** The player around the film, with the site's own buttons in it. */
  const player = (v) => {
    const r = v.getBoundingClientRect();
    if (!top && r.width > innerWidth * 0.7 && r.height > innerHeight * 0.6) return document.documentElement;
    let box = v;
    for (let n = v.parentElement; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
      const o = n.getBoundingClientRect();
      // Buttons may lie under the film. What is above or beside it is the page's: a title, the edge of a dialog.
      if (o.width > r.width * 1.03 || o.top < r.top - r.height * 0.03 || o.height > r.height * 1.25) break;
      box = n;
    }
    return box;
  };
  const widen = async (e) => {
    try {
      await e.requestFullscreen({ navigationUI: 'hide' });
      return true;
    } catch (refused) {
      return false;
    }
  };
  const fullscreen = async () => {
    if (document.fullscreenElement) return true;
    if (film && film.isConnected) {
      if (await widen(player(film))) {
        setTimeout(fill, 600);
        return true;
      }
      if (!top) post({ t: 'frame' });   // the page did not allow this frame: the launcher asks the page itself
      return false;
    }
    return top && widenFrame();
  };
  /** The biggest frame on the page takes the screen: the player is inside it. */
  const widenFrame = async () => {
    if (document.fullscreenElement) return true;
    const frames = [...document.querySelectorAll('iframe')].filter((f) => area(f) >= 0.12);
    frames.sort((a, b) => area(b) - area(a));
    return frames.length > 0 && widen(frames[0]);
  };
  /** Some players keep their old size in full screen: stretch what lies between the screen and the film. */
  const fill = () => {
    const full = document.fullscreenElement;
    if (!full || !film || full === film || !inside(full, film)) return;
    const r = film.getBoundingClientRect();
    if (r.width > innerWidth * 0.9 || r.height > innerHeight * 0.9) return;
    for (let n = film; n && n !== full; n = n.parentElement) {
      filled.push([n, n.getAttribute('style')]);
      for (const [k, value] of [['position', 'absolute'], ['left', '0'], ['top', '0'], ['width', '100%'], ['height', '100%'],
        ['max-width', 'none'], ['max-height', 'none'], ['margin', '0'], ['padding', '0'], ['transform', 'none']])
        n.style.setProperty(k, value, 'important');
    }
    film.style.setProperty('object-fit', 'contain', 'important');
  };
  document.addEventListener('fullscreenchange', () => {
    if (document.fullscreenElement) return;
    for (const [n, style] of filled) style === null ? n.removeAttribute('style') : n.setAttribute('style', style);
    filled = [];
  });

  const inPage = new WeakSet();   // films that stay in the page's own player
  /** The launcher's own player shows a film sharper, where the page's <video> openly names the film's address. */
  const direct = (v) => {
    if (inPage.has(v) || !/^https:/.test(v.currentSrc) || v.srcObject || v.mediaKeys || v.playbackRate !== 1) return false;
    if (!isFinite(v.duration) || v.duration < 600) return false;   // an advert or a clip
    if ([...v.textTracks].some((t) => t.mode === 'showing')) return false;
    film = v;
    v.pause();
    post({ t: 'direct', u: v.currentSrc, c: v.currentTime || 0, d: v.duration });
    return true;
  };

  for (const name of ['play', 'playing', 'pause', 'seeked', 'ended', 'durationchange', 'timeupdate'])
    document.addEventListener(name, (event) => {
      const v = event.target;
      if (!(v instanceof HTMLVideoElement) || !choose(v)) return;
      // The person has just pressed Play: straight to full screen.
      if (name === 'playing' && area(v) >= 0.12) {
        const pressed = navigator.userActivation && navigator.userActivation.isActive;
        if ((pressed || document.fullscreenElement) && direct(v)) return;
        if (pressed) fullscreen();
      }
      if (name !== 'timeupdate' || Date.now() - told > 900) tell();
    }, true);

  // The launcher presses F9 for "full screen": a page may only do it right after a key or a press.
  window.addEventListener('keydown', (event) => {
    if (event.key !== 'F9' || !event.isTrusted) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    fullscreen();
  }, true);

  // ---- advert windows ---------------------------------------------------------------------------------

  const elsewhere = (url) => {
    try {
      return new URL(url, location.href).host !== location.host;
    } catch (bad) {
      return true;
    }
  };
  window.open = function (url) {
    if (top && url && !elsewhere(url)) location.href = url;
    else post({ t: 'ad' });
    return null;
  };
  const newWindow = (a) => a.target && !['_self', '_top', '_parent'].includes(a.target.toLowerCase());
  const click = HTMLElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (newWindow(this) && elsewhere(this.href)) return post({ t: 'ad' });
    if (newWindow(this)) this.target = '_self';
    return click.call(this);
  };
  window.addEventListener('click', (event) => {
    const path = event.composedPath();
    const a = path.find((n) => n instanceof HTMLAnchorElement && n.href);
    if (!a || !newWindow(a)) return;
    if (elsewhere(a.href) && (!top || !event.isTrusted || area(a) > 0.5)) {
      event.preventDefault();
      event.stopImmediatePropagation();
      post({ t: 'ad' });
      return;
    }
    a.target = '_self';   // the TV shows one page at a time
  }, true);

  // ---- the launcher -----------------------------------------------------------------------------------

  port.onmessage = (event) => {
    const [what, a, b, c] = String(event.data).split(' ');
    if (what === 'jump') {
      go({ dir: a, x: b * innerWidth, y: c * innerHeight, ox: 0, oy: 0, w: innerWidth, h: innerHeight, n: event.data });
    } else if (what === 'frame') widenFrame();
    else if (film) {
      if (what === 'toggle') film.paused ? film.play().catch(() => {}) : film.pause();
      else if (what === 'pause') film.pause();
      else if (what === 'to' && isFinite(a)) film.currentTime = Math.max(0, +a);
      else if (what === 'stay' && isFinite(a)) {
        inPage.add(film);
        film.currentTime = Math.max(0, +a);
        film.play().catch(() => {});
      }
      tell();
    }
  };
  document.addEventListener('focusin', (event) => {
    const e = event.composedPath()[0];
    if (e && (e.isContentEditable || e.tagName === 'TEXTAREA' || (e.tagName === 'INPUT'
      && !/^(button|submit|reset|checkbox|radio|range|color|file|image)$/.test(e.type)))
      && navigator.userActivation && navigator.userActivation.isActive) {
      const at = e.getBoundingClientRect().top;   // the keyboard covers the lower half
      if (at > innerHeight * 0.4) scrollBy({ top: at - innerHeight * 0.25, behavior: 'instant' });
      post({ t: 'type' });
    }
  });
  post({ t: 'hello' });
})();
