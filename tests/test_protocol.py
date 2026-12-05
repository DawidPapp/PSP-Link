"""Run the actual PSP protocol functions with POSIX filesystem/socket shims."""
from pathlib import Path
import socket
import subprocess
import tempfile
import struct
import os

project = Path(__file__).resolve().parents[1]
source = (project / 'psp/main.c').read_text()
functions = source[source.index('static bool ready('):source.index('static void disconnect(')]
shim = (project / 'tests/host_shim.h').read_text()

with tempfile.TemporaryDirectory() as temporary:
    root = Path(temporary)
    (root / 'Transfer').mkdir()
    (root / 'GAME').mkdir()
    (root / 'host.c').write_text(shim + functions +
        '\nint main(int argc,char **argv){if(argc!=2)return 2;serve(atoi(argv[1]));return 0;}\n')
    subprocess.run(['cc', '-Wall', '-Wextra', '-Werror', '-I'+str(project/'psp'), str(root/'host.c'), '-lz', '-o', str(root/'host')], check=True)

    def session(command, body=None, interrupt=False, fault="", write_fault=False):
        client, server = socket.socketpair()
        proc = subprocess.Popen([str(root/'host'), str(server.fileno())],
                                pass_fds=[server.fileno()], cwd=root,
                                env={**os.environ, "LINK_RENAME_FAULT": fault, **({"LINK_WRITE_FAULT":"1"} if write_fault else {})})
        server.close()
        client.settimeout(5)
        stream = client.makefile('rb')
        client.sendall(command.encode())
        response = stream.readline()
        if body is not None and response == b'GO\n':
            if body:
                try: client.sendall(body)
                except BrokenPipeError: pass
            if interrupt:
                client.shutdown(socket.SHUT_WR)
            response = stream.readline()
        while response.startswith(b'CHECK '):
            assert 0 <= int(response.split()[1]) <= 100
            response = stream.readline()
        if command.split()[1] == 'GET' and response.startswith(b'OK '):
            response += stream.read(int(response.split()[1]))
        if command.split()[1] == 'LIST' and response == b'OK\n':
            response += stream.read()
        stream.close()
        client.close()
        assert proc.wait(timeout=5) == 0
        return response

    def rejected(command, body=None, **kwargs):
        assert session(command, body, **kwargs).startswith(b'ERR'), command

    body = 'Zażółć gęślą jaźń!\n'.encode()
    assert session(f'123456 PUT test.txt {len(body)}\n', body) == b'OK\n'
    assert session('123456 GET test.txt 0\n') == f'OK {len(body)}\n'.encode() + body
    assert session('123456 PUT empty.txt 0\n', b'') == b'OK\n'
    assert b'test.txt\n' in session('123456 LIST - 0\n')
    rejected('123456 PUT test.txt 1\n', b'x')
    rejected('123456 PUT ../bad.txt 1\n')
    rejected('123456 PUT huge.txt 1048577\n')
    rejected('123456 PUT broken.txt 100\n', b'x', interrupt=True)
    assert not (root/'Transfer/broken.txt').exists()

    # A real, compiled PBP is copied without changing any bytes.
    pbp = (project/'psp/EBOOT.PBP').read_bytes()
    assert session(f'123456 APP Demo {len(pbp)}\n', pbp) == b'OK\n'
    assert (root/'GAME/Demo/EBOOT.PBP').read_bytes() == pbp
    rejected(f'123456 APP Demo {len(pbp)}\n')
    (root/'GAME/Existing').mkdir()
    rejected(f'123456 APP Existing {len(pbp)}\n')
    assert (root/'GAME/Demo/EBOOT.PBP').read_bytes() == pbp
    for name in ['../Escape', '/Escape', 'a/b', 'a\\b', '.', 'a:b', 'PSPLink', 'psplink', 'x'*41]:
        rejected(f'123456 APP {name} 40\n')
    rejected('000000 APP Denied 40\n')
    for size in ['0', '39', '33554433', '-1']:
        rejected(f'123456 APP BadSize {size}\n')
    bad = bytearray(40)
    rejected('123456 APP Invalid 40\n', bad)
    bad[:4] = b'\0PBP'
    for i in range(8, 40, 4):
        struct.pack_into('<I', bad, i, 40)
    struct.pack_into('<I', bad, 12, 41)
    rejected('123456 APP BadOffset 40\n', bad)
    rejected(f'123456 APP Broken {len(pbp)}\n', pbp[:40], interrupt=True)
    for name in ['Invalid', 'BadOffset', 'Broken', 'Denied', 'BadSize']:
        assert not (root/'GAME'/name).exists()
    assert not (root/'Transfer/.incoming').exists()
    # Never report success on a no-op rename, partial target, or failed rename.
    for fault in ['noop', 'error', 'truncate', 'badheader']:
        name = 'Fault_' + fault
        rejected(f'123456 APP {name} {len(pbp)}\n', pbp, fault=fault)
        assert not (root/'GAME'/name).exists()
    # Exact maximum is accepted and streamed in bounded buffers.
    payload = bytearray(32 * 1024 * 1024)
    payload[:40] = pbp[:40]
    assert session(f'123456 APP Maximum {len(payload)}\n', payload) == b'OK\n'
    assert (root/'GAME/Maximum/EBOOT.PBP').stat().st_size == len(payload)
    # Android ZIP -> actual PSP receiver, without Android or PSP mocks in the format.
    subprocess.run(['java', 'com.sun.tools.javac.Main', '-d', str(root),
        str(project/'android/src/pl/psplink/AppPackage.java'),
        str(project/'android/src/pl/psplink/ZipPackage.java'),
        str(project/'android/src/pl/psplink/IsoImage.java'),str(project/'tests/IsoImageTest.java'),
        str(project/'tests/ZipPackageTest.java'), str(project/'tests/AppPackageTest.java')], check=True)
    subprocess.run(['java','-Djava.io.tmpdir='+str(root),'-cp',str(root),'AppPackageTest',str(project/'psp/EBOOT.PBP')],check=True)
    subprocess.run(['java','-Djava.io.tmpdir='+str(root),'-cp',str(root),'ZipPackageTest',str(root),str(project/'psp/EBOOT.PBP')],check=True)
    pkg=(root/'good.pkg').read_bytes()
    assert session(f'123456 PKG ZipDemo {len(pkg)}\n',pkg)==b'OK\n'
    assert (root/'GAME/ZipDemo/EBOOT.PBP').read_bytes()==pbp
    assert (root/'GAME/ZipDemo/data/music/theme.bin').read_bytes()==b'hello assets'
    assert (root/'GAME/ZipDemo/empty').is_dir()
    assert (root/'GAME/ZipDemo/zero.txt').read_bytes()==b''
    rejected(f'123456 PKG ZipDemo {len(pkg)}\n')
    import zlib
    def package(items):
        result=b'PLPK0001'+struct.pack('>I',len(items))
        for path,body,kind in items:
            path=path.encode()
            result+=struct.pack('>BH',kind,len(path))+path+struct.pack('>II',len(body),zlib.crc32(body))+body
        return result
    def bad_package(body, **kwargs):
        rejected(f'123456 PKG InvalidZip {len(body)}\n',body,**kwargs)
        assert not (root/'GAME/InvalidZip').exists()
    for path in ['../Escape','/Escape','a\\b','a:b','a/../b','a//b','a.','PSPLINK.TMP']:
        bad_package(package([(path,b'x',0)]))
    for items in [[], [('x',b'x',0)], [('EBOOT.PBP',b'no',0)],
                  [('EBOOT.PBP',pbp,0),('eboot.pbp',pbp,0)],
                  [('EBOOT.PBP',pbp,0),('data/x',b'x',0)],
                  [('EBOOT.PBP',pbp,0),('data',b'',1),('DATA',b'',1)],
                  [('EBOOT.PBP',pbp,0),('data',b'',1),('data/x',b'x',0),('data',b'',0)]]:
        bad_package(package(items))
    changed=bytearray(pkg);changed[-1]^=1;bad_package(changed)
    bad_package(pkg+b'trailing')
    for fault in ['noop','error','truncate','badheader']:
        bad_package(pkg,fault=fault)
    rejected(f'123456 PKG InterruptedZip {len(pkg)}\n',pkg[:100],interrupt=True)
    assert not (root/'GAME/InterruptedZip').exists()
    rejected(f'123456 PKG InterruptedLate {len(pkg)}\n',pkg[:-1],interrupt=True)
    assert not (root/'GAME/InterruptedLate').exists()
    rejected('123456 PKG HugeZip 134217729\n')
    rejected('000000 PKG DeniedZip 12\n')
    save=(root/'save.pkg').read_bytes()
    assert session(f'123456 SAVE ULES00001DATA {len(save)}\n',save)==b'OK\n'
    assert not (root/'GAME/ULES00001DATA').exists()
    assert (root/'SAVEDATA/ULES00001DATA/DATA.BIN').read_bytes()==b'hello assets'
    assert (root/'SAVEDATA/ULES00001DATA/sub/extra.bin').read_bytes()==b'hello assets'
    assert (root/'SAVEDATA/ULES00001DATA/PARAM.SFO').read_bytes()==b'\0PSF'+b'\0'*16
    rejected(f'123456 SAVE ULES00001DATA {len(save)}\n')
    assert (root/'SAVEDATA/ULES00001DATA/DATA.BIN').read_bytes()==b'hello assets'
    for fault in ['noop','error','truncate','badheader']:
        rejected(f'123456 SAVE SaveFault {len(save)}\n',save,fault=fault)
        assert not (root/'SAVEDATA/SaveFault').exists()
    for body in [package([('PARAM.SFO',b'bad',0)]),package([('DATA.BIN',b'x',0)]),
                 package([('../escape',b'x',0)]),package([('PARAM.SFO',b'BAD!'+b'\0'*16,0)])]:
        rejected(f'123456 SAVE SaveFault {len(body)}\n',body)
        assert not (root/'SAVEDATA/SaveFault').exists()
    for cut in [30,len(save)-1]:
        rejected(f'123456 SAVE SaveFault {len(save)}\n',save[:cut],interrupt=True)
        assert not (root/'SAVEDATA/SaveFault').exists()
    rejected(f'000000 SAVE BadPin {len(save)}\n')
    rejected(f'123456 SAVE ../Escape {len(save)}\n')
    # Synthetic sector-aligned image with an ISO9660 primary volume descriptor.
    iso=bytearray(64*1024*1024)
    iso[32768:32775]=b'\x01CD001\x01'
    (root/'fixture.iso').write_bytes(iso)
    (root/'prefix.iso').write_bytes(iso[:65536])
    subprocess.run(['java','-Djava.io.tmpdir='+str(root),'-cp',str(root),'IsoImageTest',
        str(root/'fixture.iso'),str(root/'staged.iso'),str(root/'prefix.iso')],check=True)
    payload=struct.pack('>I',zlib.crc32(iso))+iso
    assert session(f'123456 ISO Game {len(iso)}\n',payload)==b'OK\n'
    assert (root/'ISO/Game.iso').read_bytes()==iso
    rejected(f'123456 ISO Game {len(iso)}\n')
    assert (root/'ISO/Game.iso').read_bytes()==iso
    small=iso[:65536];body=struct.pack('>I',zlib.crc32(small))+small
    for fault in ['noop','error','truncate','badheader']:
        rejected(f'123456 ISO BrokenIso {len(small)}\n',body,fault=fault)
        assert not (root/'ISO/BrokenIso.iso').exists()
        assert not (root/'ISO/.BrokenIso.part').exists()
    rejected(f'123456 ISO BrokenIso {len(small)}\n',body,write_fault=True)
    for cut in [2,100,len(body)-1]:
        rejected(f'123456 ISO BrokenIso {len(small)}\n',body[:cut],interrupt=True)
        assert not (root/'ISO/.BrokenIso.part').exists()
    rejected(f'123456 ISO BadCrc {len(small)}\n',b'BAD!'+small)
    invalid=bytearray(small);invalid[32768]=0
    rejected(f'123456 ISO BadHeader {len(invalid)}\n',struct.pack('>I',zlib.crc32(invalid))+invalid)
    for n in [0,32768,65535,2147483648,4294967296+65536,-1]:
        rejected(f'123456 ISO Size {n}\n')
    for name in ['../Escape','/Escape','a.iso','a/b','a\\b','x'*41]:
        rejected(f'123456 ISO {name} 65536\n')
    rejected('000000 ISO Denied 65536\n')
    (root/'ISO/.Stale.part').write_bytes(b'preserve')
    rejected('123456 ISO Stale 65536\n')
    assert (root/'ISO/.Stale.part').read_bytes()==b'preserve'
    assert not (root/'GAME/Game').exists()
    print('PASS: 64 MiB ISO streaming and readback CRC, no overwrite, stale partial preservation, bad CRC/header, interrupted write, disk failure, rename faults, size overflow/path/PIN rejection.')
    print('PASS: save ZIP -> SAVEDATA exact bytes/tree, existing save preserved, interrupted uploads cleaned, bad SFO/path/PIN/rename rejected.')
    print('PASS: Android ZIP package -> PSP receiver; exact tree/bytes; CRC, duplicate names, missing EBOOT, traversal, interrupted transfer, rename faults, no overwrite and recursive cleanup.')
    print('PASS: same-directory rename only; false success, truncation and bad header rejected; TXT regression; real PBP bytes; 32 MiB; bad header/offset/size/PIN/path; no overwrite; interrupted transfer cleanup.')
