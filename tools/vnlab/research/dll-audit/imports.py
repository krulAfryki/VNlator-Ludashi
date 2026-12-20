#!/usr/bin/env python3
"""Import scan for the VN lab: `imports.py <pe> ...` prints JSON {path: {machine, imports, delay}}.
Needs pefile (pip install pefile). Run with -I; it only parses PE headers, never executes the files."""
import json, sys
import pefile

out = {}
for path in sys.argv[1:]:
    try:
        pe = pefile.PE(path, fast_load=True)
        pe.parse_data_directories(directories=[
            pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_IMPORT'],
            pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_DELAY_IMPORT']])
        imp = [e.dll.decode('latin1').lower() for e in getattr(pe, 'DIRECTORY_ENTRY_IMPORT', [])]
        dly = [e.dll.decode('latin1').lower() for e in getattr(pe, 'DIRECTORY_ENTRY_DELAY_IMPORT', [])]
        out[path] = {'machine': hex(pe.FILE_HEADER.Machine), 'imports': sorted(set(imp)), 'delay': sorted(set(dly))}
    except Exception as ex:
        out[path] = {'error': str(ex)}
json.dump(out, sys.stdout, indent=1)
