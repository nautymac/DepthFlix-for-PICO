# Makes an emulator-only copy of an APK: "dc civac, xN" in libxul.so, which the PICO emulator's ARM
# translator does not know, becomes a nop. Usage: emupatch.py in.apk out.apk
import sys, zipfile, struct, subprocess, os
src, dst = sys.argv[1:3]
BT = 'D:/DevTools/Android/Sdk/build-tools/36.0.0/'
tmp = dst + '.tmp'
zi = zipfile.ZipFile(src); zo = zipfile.ZipFile(tmp, 'w')
for i in zi.infolist():
    if i.filename.startswith('META-INF/') and i.filename.rsplit('.', 1)[-1] in ('SF', 'RSA', 'MF'): continue
    d = zi.read(i)
    if i.filename.endswith('libxul.so'):
        b = bytearray(d); n = 0
        for op in (b'\x7e\x0b\xd5', b'\x75\x0b\xd5'):  # dc civac, ic ivau
            at = 0
            while True:
                at = b.find(op, at + 1)
                if at < 0: break
                if (at - 1) % 4 == 0 and (b[at - 1] & 0xe0) == 0x20:
                    b[at - 1:at + 3] = b'\x1f\x20\x03\xd5'; n += 1
        print('patched', n); d = bytes(b)
    zo.writestr(i, d, compress_type=i.compress_type, compresslevel=1)
zo.close()
subprocess.check_call([BT + 'zipalign.exe', '-f', '-p', '4', tmp, dst]); os.remove(tmp)
subprocess.check_call(['cmd', '/c', BT.replace('/', '\\') + 'apksigner.bat', 'sign', '--ks', os.path.expanduser('~/.android/debug.keystore'), '--ks-pass', 'pass:android', dst])
