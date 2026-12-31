# A demo cinema over https: 8443 is the film site, 8444 the player's own site.
import http.server, os, re, ssl, sys, threading
M = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'm')
CSS = '''<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width"><style>*{box-sizing:border-box}body{margin:0;background:#14161c;color:#f3efe6;font:18px/1.4 sans-serif}header{display:flex;gap:28px;align-items:center;padding:16px 32px;background:#1d2029}header b{font-size:24px;color:#ffc04a;margin-right:20px}a{color:inherit;text-decoration:none}h2{margin:20px 32px 12px;font-size:22px}.g{display:grid;grid-template-columns:repeat(4,1fr);gap:18px;padding:0 32px}.g a{display:block}.g img{width:100%;aspect-ratio:16/9;object-fit:cover;border-radius:8px;display:block;margin-bottom:6px;background:#333}small{color:#a9a597}</style>'''
HEAD = '<header><b>Демо кино</b><a href="/">Фильмдер</a><a href="/new">Жаңа</a><a href="/top">Танымал</a></header>'
def cards(items): return '<div class=g>' + ''.join(f'<a href="/film"><img src="/{i}.jpg">{n}<br><small>{s}</small></a>' for i, n, s in items) + '</div>'
SITE = CSS + '<title>Демо кино</title>' + HEAD + '<h2>Фильмдер</h2>' + cards([(0,'Tears of Steel','2012 · 12 мин'),(1,'Амстердам','1-бөлім'),(2,'Зертхана','2-бөлім'),(3,'Көпір','3-бөлім')]) + '<h2>Жалғасы</h2>' + cards([(4,'Роботтар','4-бөлім'),(5,'Шабуыл','5-бөлім'),(6,'Кездесу','6-бөлім'),(7,'Соңы','7-бөлім')]) + '<p style="margin:24px 32px"><small>Tears of Steel, © Blender Foundation, CC BY</small>'
PAGE = CSS + '<title>Tears of Steel</title>' + HEAD + '<h2>Tears of Steel</h2><div style="display:flex;gap:28px;padding:0 32px"><iframe src="https://10.0.2.2:8444/player" width=620 height=349 style="border:0;border-radius:8px"></iframe><div style="flex:1">2012 · 12 мин · фантастика<p>Болашақтағы Амстердам: бір топ адам роботтарды тоқтатпақ.<p><small>© Blender Foundation, CC BY</small></div></div>'
PLAYER = '''<!doctype html><meta charset=utf-8><style>body{margin:0;background:#000;overflow:hidden}video{width:100vw;height:100vh;display:block}button{position:absolute;border:0;border-radius:8px;color:#fff;background:#000b;font:600 17px sans-serif;padding:8px 14px}</style><video id=v src=/film.mp4 poster=/poster.jpg></video><button id=big style="left:calc(50% - 42px);top:calc(50% - 32px);width:84px;height:64px;font-size:30px;background:#e5453a">&#9654;</button><button style="right:112px;bottom:14px" onclick="this.textContent='Субтитр ✓'">Субтитр</button><button style="right:14px;bottom:14px" onclick="this.textContent='1080p'">720p</button><script>big.onclick=()=>{v.play();big.remove()};for(const n of["play","pause","seeked"])v.addEventListener(n,()=>console.log("VIDEO "+n+" "+v.currentTime.toFixed(1)))</script>'''
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.0'
    def do_GET(self):
        p = self.path.split('?')[0]
        f = os.path.join(M, os.path.basename(p))
        if p == '/guard.mp4':
            if not self.headers.get('Sec-Fetch-Dest'): self.send_error(403); return
            f = os.path.join(M, 'film.mp4')
        if re.fullmatch(r'/\w+\.(jpg|mp4)', p) and os.path.exists(f):
            size = os.path.getsize(f); m = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range', ''))
            a = int(m[1]) if m else 0; e = int(m[2]) if m and m[2] else size - 1
            self.send_response(206 if m else 200)
            self.send_header('Content-Type', 'video/mp4' if p.endswith('4') else 'image/jpeg'); self.send_header('Accept-Ranges', 'bytes')
            if m: self.send_header('Content-Range', f'bytes {a}-{e}/{size}')
            self.send_header('Content-Length', str(e - a + 1)); self.end_headers()
            with open(f, 'rb') as d:
                d.seek(a); left = e - a + 1
                try:
                    while left > 0:
                        b = d.read(min(262144, left)); self.wfile.write(b); left -= len(b)
                except OSError: pass
            return
        body = (PLAYER if p == '/player' else PLAYER.replace('/film.mp4','/guard.mp4') if p == '/playerg' else PAGE.replace('8444/player','8444/playerg') if p == '/filmg' else PAGE if p == '/film' else SITE).encode()
        self.send_response(200); self.send_header('Content-Type', 'text/html; charset=utf-8'); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
    def log_message(self, f, *a): print(self.server.server_port, f % a, flush=True)
for port in (8443, 8444):
    s = http.server.ThreadingHTTPServer(('0.0.0.0', port), H)
    c = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); c.load_cert_chain(sys.argv[1], sys.argv[2])
    s.socket = c.wrap_socket(s.socket, server_side=True)
    threading.Thread(target=s.serve_forever).start()
