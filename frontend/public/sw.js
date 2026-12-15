/*
 * Service worker do ParkingPro. De proposito, ele NAO guarda:
 *  - paginas HTML: o index.html leva um nonce da CSP que muda a cada acesso, e a versao nova chega na hora;
 *  - nada de /api: sao dados pessoais de clientes (LGPD) e do usuario logado.
 * Guarda so os arquivos estaticos e uma tela de "sem conexao".
 */
const CACHE = 'parkingpro-v1';
const OFFLINE = ['/offline.html', '/offline.css', '/brand/logo.svg'];
/** Arquivos com hash no nome (nunca mudam de conteudo) e as imagens do app. */
const ESTATICOS = /^\/(?:[\w-]+-[A-Z0-9]{8}\.(?:js|css)|icons\/.+\.png|brand\/.+\.svg)$/;
const MAXIMO = 80;

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(OFFLINE)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches
      .keys()
      .then((nomes) => Promise.all(nomes.filter((n) => n !== CACHE).map((n) => caches.delete(n))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (e) => {
  const req = e.request;
  const url = new URL(req.url);
  if (req.method !== 'GET' || url.origin !== self.location.origin || url.pathname.startsWith('/api/')) return;

  if (req.mode === 'navigate') {
    e.respondWith(fetch(req).catch(() => caches.match('/offline.html')));
    return;
  }
  if (!ESTATICOS.test(url.pathname) && !OFFLINE.includes(url.pathname)) return;

  e.respondWith(
    caches.match(req).then(
      (salvo) =>
        salvo ||
        fetch(req).then((res) => {
          if (res.ok) {
            const copia = res.clone();
            e.waitUntil(guardar(req, copia));
          }
          return res;
        }),
    ),
  );
});

/** Cada publicacao traz arquivos com nomes novos: descarta os mais antigos para o cache nao crescer sem fim. */
async function guardar(req, res) {
  const cache = await caches.open(CACHE);
  await cache.put(req, res);
  const chaves = (await cache.keys()).filter((k) => !OFFLINE.includes(new URL(k.url).pathname));
  await Promise.all(chaves.slice(0, Math.max(0, chaves.length - MAXIMO)).map((k) => cache.delete(k)));
}
