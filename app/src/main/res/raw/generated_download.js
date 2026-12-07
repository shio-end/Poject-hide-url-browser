(() => {
  if (window !== top || !window.VeilFilePort || window.__veilOfferFile) return;
  const port = window.VeilFilePort;
  let job;
  const chunkSize = 32768;
  async function offer(url, name) {
    if (job || !/^(blob:|data:)/i.test(url)) return;
    const item = {id: String(Date.now()) + '-' + Math.random(), offset: 0};
    job = item;
    try {
      const response = await fetch(url);
      if (!response.ok) throw Error();
      item.file = await response.blob();
      port.postMessage(JSON.stringify({kind:'offer', id:item.id, name:name || '',
        type:item.file.type, size:item.file.size}));
    } catch (_) { job = null; port.postMessage(JSON.stringify({kind:'failed', id:item.id})); }
  }
  window.__veilOfferFile = offer;
  port.onmessage = async event => {
    const m = JSON.parse(event.data), item = job;
    if (!item || item.id !== m.id) return;
    if (m.kind === 'close') { job = null; return; }
    if (m.kind !== 'read' || item.busy) return;
    item.busy = true;
    try {
      const bytes = new Uint8Array(await item.file.slice(item.offset, item.offset + chunkSize).arrayBuffer());
      item.offset += bytes.length;
      port.postMessage(JSON.stringify({kind:'chunk', id:item.id,
        data:btoa(String.fromCharCode.apply(null, bytes))}));
    } catch (_) { port.postMessage(JSON.stringify({kind:'failed', id:item.id})); }
    finally { item.busy = false; }
  };
  function generated(a) {
    return a && a.hasAttribute('download') && /^(blob:|data:)/i.test(a.href);
  }
  function driveFile(url) {
    return ['https://drive.google.com', 'https://drive.usercontent.google.com'].includes(url.origin)
      && ['/uc', '/download'].includes(url.pathname);
  }
  // Keep explicit file links in this tab when the site requests a popup.
  document.addEventListener('click', event => {
    const a = event.composedPath().find(el => el instanceof HTMLAnchorElement);
    if (!a || !event.isTrusted || a.target.toLowerCase() !== '_blank') return;
    const url = new URL(a.href, document.baseURI);
    if (/^https?:$/.test(url.protocol) && (a.hasAttribute('download') || driveFile(url))) a.target = '_self';
  }, true);
  document.addEventListener('submit', event => {
    const form = event.target;
    if (form instanceof HTMLFormElement && form.target.toLowerCase() === '_blank'
        && driveFile(new URL(form.action, document.baseURI))) form.target = '_self';
  }, true);
  document.addEventListener('click', event => {
    const a = event.composedPath().find(el => el instanceof HTMLAnchorElement);
    if (generated(a) && !event.defaultPrevented) {
      event.preventDefault();
      offer(a.href, a.download);
    }
  });
  const click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    if (generated(this) && !this.isConnected) { offer(this.href, this.download); return; }
    return click.call(this);
  };
})();
