# Uji halaman /dispenser di Chrome (Playwright) dengan relay asli dan aplikasi tiruan (apk_tiruan.mjs).
# pip install playwright; python3 uji_halaman.py [folder_tangkapan_layar]. Butuh google-chrome.
import subprocess, time, os, sys, re, json
from playwright.sync_api import sync_playwright

RELAY = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
OUT = sys.argv[1] if len(sys.argv) > 1 else '/tmp/uji_dispenser'
os.makedirs(OUT, exist_ok=True)
PORT = 18890
base = f'http://127.0.0.1:{PORT}'
env = dict(os.environ, PORT=str(PORT), DB_PATH=f'/tmp/relay-uji-{os.getpid()}.db', TICK_MS='1000')
relay = subprocess.Popen(['node', '--disable-warning=ExperimentalWarning', 'server.mjs'], cwd=RELAY, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
time.sleep(1.5)
apk = subprocess.Popen(['node', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'apk_tiruan.mjs'), base], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
kode = None
for _ in range(50):
    line = apk.stdout.readline()
    m = re.match(r'KODE (\d{6})', line)
    if m: kode = m.group(1); break
assert kode, 'no code'
errors, hasil = [], []
def cek(nama, ok, info=''):
    hasil.append((nama, bool(ok), info)); print(('LULUS ' if ok else 'GAGAL ') + nama, info)

with sync_playwright() as p:
    b = p.chromium.launch(executable_path='/usr/bin/google-chrome', args=['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'])
    pg = b.new_page(viewport={'width': 1440, 'height': 900})
    pg.on('console', lambda m: errors.append(m.text) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: errors.append(str(e)))
    pg.goto(base + '/dispenser?grafis=tetap')
    pg.click('#bSuara')
    pg.fill('#kode', kode); pg.click('#bPasang')
    pg.wait_for_function("document.getElementById('cApk').textContent.includes('tersambung') && !document.getElementById('cApk').textContent.includes('tidak')", timeout=10000)
    cek('APK tersambung lewat relay', True)
    pg.wait_for_selector('#muat.hide', state='attached', timeout=60000)
    cek('model CAD termuat', True)
    pg.wait_for_function("document.getElementById('mAngka').textContent === '12'", timeout=8000)
    cek('meter isi kartrid dari aplikasi = 12', True)
    spek = pg.inner_text('#spek'); cek('spesifikasi dari CAD', '130,0 × 130,0 × 212,0' in spek, spek.split('\n')[1] if '\n' in spek else spek)
    time.sleep(2.5); pg.screenshot(path=f'{OUT}/01_alarm_34depan.png')
    cek('strip fase: Jam minum aktif saat ALARM', 'JAM MINUM' in pg.inner_text('#faseNama'))
    # satu dosis lewat tombol ▶
    pg.click('#bDosis')
    pg.wait_for_function("document.querySelector('[data-k=MENGELUARKAN]').classList.contains('on')", timeout=8000)
    time.sleep(1.0); pg.screenshot(path=f'{OUT}/02_keluar_followcam.png')
    cek('Follow-cam aktif saat kantong keluar', 'FOLLOW-CAM' in pg.inner_text('#mode'))
    pg.wait_for_function("document.querySelector('[data-k=DI_BAKI]').classList.contains('on')", timeout=10000)
    time.sleep(0.6); pg.screenshot(path=f'{OUT}/03_di_baki.png')
    pg.wait_for_function("document.getElementById('bDosisTxt').textContent.startsWith('15')", timeout=10000)
    cek('dosis tercatat naik 14 -> 15 (DOSE_TAKEN di aplikasi tiruan)', True)
    cek('kartrid berkurang 12 -> 11', pg.inner_text('#mAngka') == '11')
    time.sleep(3.5)
    cek('Follow-cam kembali sesudah dosis', 'FOLLOW-CAM' not in pg.inner_text('#mode'))
    # Inspect: potongan + label
    pg.click('#preset button[data-p="5"]'); time.sleep(1.4)
    pg.click('#bInspect'); time.sleep(0.2)
    pg.click('#saklar [data-s=label]'); time.sleep(0.5)
    pg.screenshot(path=f'{OUT}/04_potongan_label.png')
    n_lbl = pg.evaluate("[...document.querySelectorAll('.hl')].filter(e=>!e.classList.contains('hide')).length")
    cek('label hotspot tampil di potongan', n_lbl >= 4, f'{n_lbl} label')
    pg.click('#preset button[data-p="0"]'); time.sleep(1.4)
    pg.screenshot(path=f'{OUT}/05_label_34depan.png')
    pg.click('#preset button[data-p="3"]'); time.sleep(1.4)
    pg.screenshot(path=f'{OUT}/06_belakang.png')
    # skenario lain
    pg.click('#bSkenario'); time.sleep(0.4)
    pg.click('#bReset'); time.sleep(1.0)
    pg.click('#bTutupLaci'); time.sleep(0.3)
    pg.click('#bJariLain'); time.sleep(0.8)
    cek('sidik jari lain ditolak', 'ditolak' in pg.inner_text('#pesan'))
    pg.click('#bSkenario'); time.sleep(0.4)
    pg.check('#tMacet'); pg.click('#bTutupLaci'); time.sleep(0.3)
    pg.click('#bJari'); time.sleep(0.8); pg.click('#bTangan')
    pg.wait_for_function("document.querySelector('[data-k=MACET]').classList.contains('on')", timeout=12000)
    cek('roller macet: keadaan MACET dan strip merah', 'MACET' in pg.inner_text('#faseNama'))
    cek('panel langkah: macet diarahkan ke skenario', 'macet' in pg.inner_text('#langkahJudul').lower())
    time.sleep(0.5); pg.screenshot(path=f'{OUT}/07_macet.png')
    pg.click('#bSkenario'); time.sleep(0.4)
    pg.click('#bBebas'); time.sleep(0.8); pg.click('#bTutupLaci'); time.sleep(0.3)
    cek('panel langkah: sesudah macet diatasi, ulurkan tangan', 'tangan' in pg.inner_text('#langkahJudul').lower())
    pg.click('#bTangan')
    pg.wait_for_function("document.querySelector('[data-k=DI_BAKI]').classList.contains('on')", timeout=12000)
    pg.click('#bAmbil'); time.sleep(0.8)
    pg.click('#bSkenario'); time.sleep(0.4)
    pg.click('#bKosong'); time.sleep(0.8)
    cek('kartrid kosong: meter 0', pg.inner_text('#mAngka') == '0')
    pg.click('#bPadam'); time.sleep(0.8)
    cek('listrik padam', 'baterai' in pg.inner_text('#info'))
    pg.click('#bSlow'); time.sleep(0.3)
    cek('Slow-Mo menyala', 'SLOW MOTION' in pg.inner_text('#mode'))
    # layar kecil
    m = b.new_page(viewport={'width': 400, 'height': 860}, device_scale_factor=2)
    m.on('pageerror', lambda e: errors.append('mobile: ' + str(e)))
    m.goto(base + '/dispenser'); m.evaluate("localStorage.clear()")
    m.click('#bSuara'); time.sleep(0.3)
    m.wait_for_selector('#muat.hide', state='attached', timeout=60000); time.sleep(1.5)
    m.screenshot(path=f'{OUT}/08_hp.png', full_page=True)
    fps = pg.evaluate("new Promise(r=>{let n=0;const t0=performance.now();function f(){n++; if(performance.now()-t0<2000) requestAnimationFrame(f); else r(n/2)} requestAnimationFrame(f)})")
    print('fps (headless, render perangkat lunak):', fps)
    b.close()
cek('tidak ada galat JavaScript', not errors, '; '.join(errors[:5]))
apk.terminate(); relay.terminate()
json.dump(hasil, open(f'{OUT}/hasil.json', 'w'), indent=1)
print('SELESAI', sum(1 for h in hasil if h[1]), '/', len(hasil))
