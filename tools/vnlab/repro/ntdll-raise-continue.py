#!/usr/bin/env python3
"""Runs RtlRaiseException of the runtime's ntdll.dll (lib/wine/aarch64-windows) in Unicorn: a vectored
handler that answers "continue" must bring the program back to the caller. The Wine 11.9 file raises the
same exception again and again; with the byte patch (wine_binary_patches, Wine 6e8bf98436) it returns.
Offsets are those of the bundled wine-11.9-arm64ec.

  pip install unicorn;  ntdll-raise-continue.py NTDLL.DLL PATCHES.json
"""
import hashlib
import json
import struct
import sys

from unicorn import *
from unicorn.arm64_const import *

B = 0x180000000


def run(label, d):
    u=Uc(UC_ARCH_ARM64,UC_MODE_ARM)
    u.reg_write(UC_ARM64_REG_CPACR_EL1, 3<<20)
    u.mem_map(B,0x200000); u.mem_write(B+0x10000,d[0x10000:0x10000+917504])
    u.mem_map(0x70000000,0x40000); u.mem_map(0x71000000,0x3000)   # stack, TEB/PEB/rec, caller
    TEB,PEB,REC,CALL=0x71000000,0x71001000,0x71001800,0x71002000
    u.mem_write(TEB+0x60,struct.pack('<Q',PEB)); u.mem_write(REC,struct.pack('<IIQQI',0x406d1388,0,0,0,0))
    ret=CALL+4; u.mem_write(CALL,struct.pack('<II',0x94000000,0xd503201f))
    sp0=0x70030000; u.reg_write(UC_ARM64_REG_SP,sp0); u.reg_write(UC_ARM64_REG_X18,TEB)
    saved={r:0x1111*(i+1) for i,r in enumerate((UC_ARM64_REG_X19,UC_ARM64_REG_X20,UC_ARM64_REG_X21,UC_ARM64_REG_X22,UC_ARM64_REG_X25,UC_ARM64_REG_X26,UC_ARM64_REG_X27,UC_ARM64_REG_X29))}
    for r,v in saved.items(): u.reg_write(r,v)
    u.reg_write(UC_ARM64_REG_X0,REC); u.reg_write(UC_ARM64_REG_X30,ret)
    n={'raise':0}; res={}
    MAP=[(UC_ARM64_REG_X8,0x78),(UC_ARM64_REG_X0,0x80),(UC_ARM64_REG_X1,0x88),(UC_ARM64_REG_X27,0x90),(UC_ARM64_REG_SP,0x98),(UC_ARM64_REG_X29,0xa0),(UC_ARM64_REG_X25,0xa8),(UC_ARM64_REG_X26,0xb0),(UC_ARM64_REG_X2,0xb8),(UC_ARM64_REG_X3,0xc0),(UC_ARM64_REG_X4,0xc8),(UC_ARM64_REG_X5,0xd0),(UC_ARM64_REG_X19,0xd8),(UC_ARM64_REG_X20,0xe0),(UC_ARM64_REG_X21,0xe8),(UC_ARM64_REG_X22,0xf0)]
    def code(u,a,s,x):
        if a==B+0xc7040:   # capture_context: caller is EC code, so only the flags are written
            c=u.reg_read(UC_ARM64_REG_X0); u.mem_write(c+0x30,struct.pack('<II',0x10000b,0x1f80)); u.reg_write(UC_ARM64_REG_PC,u.reg_read(UC_ARM64_REG_X30))
        elif a==B+0x93214: # dispatch_exception: a handler answers "continue" -> NtContinue(context)
            n['raise']+=1; r,c=u.reg_read(UC_ARM64_REG_X0),u.reg_read(UC_ARM64_REG_X1)
            q=lambda o:struct.unpack('<Q',u.mem_read(c+o,8))[0]
            res['first']=res.get('first') or dict(rec_ok=r==REC,Rip=hex(q(0xf8)),Rsp=hex(q(0x98)),Rcx=hex(q(0x80)),flags=hex(q(0x30)&0xffffffff),addr=hex(struct.unpack('<Q',u.mem_read(REC+0x10,8))[0]))
            if n['raise']>=5: u.emu_stop(); return
            for reg,o in MAP: u.reg_write(reg,q(o))
            u.reg_write(UC_ARM64_REG_X30,q(0x120)); u.reg_write(UC_ARM64_REG_PC,q(0xf8))
        elif a==ret: res['returned']=True; u.emu_stop()
    u.hook_add(UC_HOOK_CODE,code)
    u.emu_start(B+0xc808c,0,count=100000)
    ok=res.get('returned') and u.reg_read(UC_ARM64_REG_SP)==sp0 and all(u.reg_read(r)==v for r,v in saved.items())
    print('%s: raised %d time(s), returned to the caller: %s, stack and saved registers intact: %s, context %s'
          % (label, n['raise'], bool(res.get('returned')), bool(ok), res['first']))
    return bool(ok)


data = open(sys.argv[1], 'rb').read()
before = run('as shipped', data)
for patch in json.load(open(sys.argv[2]))['patches']:
    if patch['sha256'] != hashlib.sha256(data).hexdigest():
        continue
    data = bytearray(data)
    for edit in patch['edits']:
        new = bytes.fromhex(edit['to'])
        data[edit['offset']:edit['offset'] + len(new)] = new
    sys.exit(0 if run('patched', bytes(data)) and not before else 1)
sys.exit('no patch for this file')
