# Uji halaman dispenser seperti di dalam APK (DispenserLokalActivity): tanpa relay. Halaman dan
# aset disajikan statis di /dispenser/ (seperti WebViewAssetLoader), dan window.TuntasApk diganti
# tiruan (apk_tiruan_dalam.js, mesin keadaan yang sama dengan apk_tiruan.mjs).
# pip install playwright; python3 uji_dalam_apk.py [folder_tangkapan_layar]. Butuh google-chrome.
import os, sys, time, json, threading, functools
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from playwright.sync_api import sync_playwright

UJI = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(UJI, '..', 'web')
OUT = sys.argv[1] if len(sys.argv) > 1 else '/tmp/uji_dispenser_apk'
os.makedirs(OUT, exist_ok=True)

class Sajian(SimpleHTTPRequestHandler):
    def translate_path(self, path):
        path = path.split('?')[0]
        if not path.startswith('/dispenser/'): return '/nonexistent'
        return os.path.join(WEB, path[len('/dispenser/'):])
    def log_message(self, *a): pass

srv = ThreadingHTTPServer(('127.0.0.1', 0), Sajian)
threading.Thread(target=srv.serve_forever, daemon=True).start()
base = f'http://127.0.0.1:{srv.server_address[1]}'
tiruan = open(os.path.join(UJI, 'apk_tiruan_dalam.js')).read()
errors, hasil, relay_dipanggil = [], [], []
def cek(nama, ok, info=''):
    hasil.append((nama, bool(ok), info)); print(('LULUS ' if ok else 'GAGAL ') + nama, info)

with sync_playwright() as p:
    b = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist', '--autoplay-policy=no-user-gesture-required'])
    pg = b.new_page(viewport={'width': 1280, 'height': 800})
    pg.add_init_script(tiruan)
    pg.on('console', lambda m: errors.append(m.text) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: errors.append(str(e)))
    pg.on('request', lambda r: relay_dipanggil.append(r.url) if '/v1/' in r.url else None)
    pg.goto(base + '/dispenser/dispenser.html?grafis=tetap')
    pg.wait_for_function("document.getElementById('cRelay').textContent === 'Di dalam aplikasi'", timeout=10000)
    cek('mode dalam aplikasi terdeteksi', True)
    cek('lapisan "ketuk untuk mulai" tidak muncul', pg.is_hidden('#suara'))
    cek('lapisan kode pasangan tidak muncul', pg.is_hidden('#pasang'))
    cek('tombol "lupakan pasangan" disembunyikan', pg.is_hidden('#bLepas'))
    pg.wait_for_selector('#muat.hide', state='attached', timeout=60000)
    cek('model CAD termuat dari /dispenser/aset', True)
    pg.wait_for_function("document.getElementById('mAngka').textContent === '12'", timeout=8000)
    cek('meter isi kartrid dari aplikasi = 12', True)
    time.sleep(2); pg.screenshot(path=f'{OUT}/01_dalam_apk.png')
    pg.click('#bDosis')
    pg.wait_for_function("document.querySelector('[data-k=MENGELUARKAN]').classList.contains('on')", timeout=8000)
    cek('kantong keluar (MENGELUARKAN)', True)
    pg.wait_for_function("document.getElementById('bDosisTxt').textContent.startsWith('15')", timeout=15000)
    cek('dosis tercatat naik 14 -> 15', True)
    cek('kartrid berkurang 12 -> 11', pg.inner_text('#mAngka') == '11')
    # Dosis hari ini sudah diambil: tombol play memulai dari alarm demo, lalu satu dosis lagi
    pg.wait_for_function("!document.getElementById('bDosis').disabled", timeout=8000)
    pg.click('#bDosis')
    pg.wait_for_function("document.querySelector('[data-k=ALARM]').classList.contains('on')", timeout=8000)
    cek('play di luar jendela: alarm demo dulu', True)
    pg.wait_for_function("document.getElementById('mAngka').textContent === '10'", timeout=30000)
    pg.wait_for_function("!document.getElementById('bDosis').disabled", timeout=8000)
    cek('play menjalankan dosis sampai diambil, lalu tombol aktif lagi', True)
    pg.wait_for_function("document.getElementById('pesan').textContent.includes('tidak menambah dosis')", timeout=10000)
    cek('kantong kedua hari ini tidak dihitung, dan halaman mengatakannya', pg.inner_text('#bDosisTxt').startswith('15'))
    pg.screenshot(path=f'{OUT}/02_sesudah_dosis.png')
    pg.click('#bInspect'); time.sleep(0.2)
    pg.click('#saklar [data-s=kualitas]'); time.sleep(0.8)
    cek('grafis hemat: tersimpan, bayangan mati', pg.evaluate("localStorage.getItem('tuntas_kualitas')") == 'hemat'
        and not pg.evaluate("document.querySelector('[data-s=kualitas]').classList.contains('on')"))
    pg.screenshot(path=f'{OUT}/02b_hemat.png')
    pg.click('#saklar [data-s=kualitas]'); time.sleep(0.5)
    pg.click('#bSkenario'); time.sleep(0.4)
    pg.click('#bReset'); time.sleep(1.0)
    pg.click('#bTutupLaci'); time.sleep(0.3)
    pg.click('#bJariLain'); time.sleep(0.8)
    cek('sidik jari lain ditolak', 'ditolak' in pg.inner_text('#pesan'))
    m = b.new_page(viewport={'width': 800, 'height': 1280})
    m.add_init_script(tiruan)
    m.on('pageerror', lambda e: errors.append('tablet tegak: ' + str(e)))
    m.goto(base + '/dispenser/dispenser.html')
    m.wait_for_selector('#muat.hide', state='attached', timeout=60000); time.sleep(1.5)
    m.screenshot(path=f'{OUT}/03_tablet_tegak.png', full_page=True)
    # Tablet layar rapat yang tersendat (Chrome perangkat lunak di sini): resolusi turun sendiri
    t = b.new_page(viewport={'width': 1280, 'height': 800}, device_scale_factor=2)
    t.add_init_script(tiruan)
    t.on('pageerror', lambda e: errors.append('tablet lambat: ' + str(e)))
    t.goto(base + '/dispenser/dispenser.html')
    t.evaluate("localStorage.removeItem('tuntas_skala'); localStorage.removeItem('tuntas_kualitas')")
    t.reload()
    t.wait_for_selector('#muat.hide', state='attached', timeout=60000)
    try:
        t.wait_for_function("localStorage.getItem('tuntas_skala') !== null", timeout=40000); turun = True
    except Exception:
        turun = False
    cek('grafis turun otomatis saat tersendat', turun and 'otomatis' in (t.evaluate("(document.getElementById('catatanGrafis')||{}).textContent") or ''),
        str(t.evaluate("localStorage.getItem('tuntas_skala')")))
    t.screenshot(path=f'{OUT}/04_turun_otomatis.png')
    b.close()
cek('tidak memanggil relay sama sekali', not relay_dipanggil, '; '.join(relay_dipanggil[:3]))
cek('tidak ada galat JavaScript', not errors, '; '.join(errors[:5]))
srv.shutdown()
json.dump(hasil, open(f'{OUT}/hasil.json', 'w'), indent=1)
print('SELESAI', sum(1 for h in hasil if h[1]), '/', len(hasil))
sys.exit(0 if all(h[1] for h in hasil) else 1)
