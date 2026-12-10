"""Check 64-bit ELF load segments in an Android App Bundle."""
import struct
import sys
import zipfile

PAGE_SIZE = 16384

with zipfile.ZipFile(sys.argv[1]) as bundle:
    libraries = sorted(name for name in bundle.namelist()
                       if name.endswith(".so") and name.split("/")[-2] in ("arm64-v8a", "x86_64"))
    if not libraries:
        sys.exit("Keine nativen 64-Bit-Bibliotheken gefunden.")
    failed = []
    for name in libraries:
        with bundle.open(name) as library:
            header = library.read(64)
            if header[:6] != b"\x7fELF\x02\x01":
                failed.append(name)
                continue
            offset = struct.unpack_from("<Q", header, 32)[0]
            entry_size, count = struct.unpack_from("<HH", header, 54)
            library.seek(offset)
            entries = [library.read(entry_size) for _ in range(count)]
            segments = [struct.unpack_from("<IIQQQQQQ", entry) for entry in entries
                        if struct.unpack_from("<I", entry)[0] == 1]
            aligned = bool(segments) and all(segment[-1] >= PAGE_SIZE and
                       (segment[2] - segment[3]) % PAGE_SIZE == 0 for segment in segments)
            print(f"{'OK' if aligned else 'FEHLER'} {name}")
            if not aligned:
                failed.append(name)
    if failed:
        sys.exit(f"{len(failed)} native Bibliothek(en) ohne 16-KB-Ausrichtung")
