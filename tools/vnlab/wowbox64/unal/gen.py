# Writes unal.c: every memory operand form at addresses around 16 byte lines, each compared with the same instruction on
# an aligned address. Registers in: eax, edx, mm0, xmm0, st0; out: the same, flags and the 48 bytes around the operand.
ops = []
def op(name, asm, flags=0, pre='', post='', align=1):
    ops.append((name, asm, flags, pre, post, align))
F = 0x8d5   # CF PF AF ZF SF OF
# integer loads
op('mov32_load', 'movl {m}, %%eax'); op('mov16_load', 'movw {m}, %%ax'); op('mov8_load', 'movb {m}, %%al'); op('mov8h_load', 'movb {m}, %%ah')
op('movzx16', 'movzwl {m}, %%eax'); op('movsx16', 'movswl {m}, %%eax'); op('movzx8', 'movzbl {m}, %%eax'); op('movsx8', 'movsbl {m}, %%eax')
op('movsx8_16', 'movsbw {m}, %%ax'); op('movzx8_16', 'movzbw {m}, %%ax')
for o in ['add','or','adc','sbb','and','sub','xor','cmp']:
    op(o+'32_rm', o+'l {m}, %%eax', F)
    op(o+'32_mr', o+'l %%eax, {m}', F)
    op(o+'16_mr', o+'w %%ax, {m}', F)
    op(o+'32_mi', o+'l $0x11223344, {m}', F)
    op(o+'32_mi8', o+'l $-3, {m}', F)
    op(o+'8_mi', o+'b $0x35, {m}', F)
    op(o+'16_rm', o+'w {m}, %%ax', F)
op('test32', 'testl %%eax, {m}', 0x8c5); op('test32_i', 'testl $0x12345678, {m}', 0x8c5); op('imul_rm', 'imull {m}, %%eax', 0x801)
op('imul_rmi', 'imull $1234, {m}, %%eax', 0x801); op('mul_m', 'mull {m}', 0x801); op('imul_m', 'imull {m}', 0x801)
op('div_m', 'xorl %%edx,%%edx\n divl {m}'); op('inc32', 'incl {m}', 0x8d4); op('dec16', 'decw {m}', 0x8d4)
op('neg32', 'negl {m}', F); op('not32', 'notl {m}'); op('shl1', 'shll $1, {m}', 0xc5); op('sar_i', 'sarl $7, {m}', 0xc5)
op('rol_i', 'roll $5, {m}', 1); op('ror16', 'rorw $3, {m}', 1); op('shr_cl', 'movb $3, %%dl\n xchgl %%ecx,%%edx\n xchgl %%ecx,%%edx\n shrl $3, {m}', 0xc5)
op('shld', 'shldl $9, %%eax, {m}', 0xc5); op('shrd', 'shrdl $9, %%eax, {m}', 0xc5)
op('bt_i', 'btl $13, {m}', 1); op('bts_i', 'btsl $13, {m}', 1); op('btr16', 'btrw $3, {m}', 1); op('btc_r', 'andl $15, %%edx\n btcl %%edx, {m}', 1)
op('bsf_m', 'bsfl {m}, %%eax', 0x40); op('bsr_m', 'bsrl {m}, %%eax', 0x40)
op('cmov', 'testl %%edx,%%edx\n cmovnel {m}, %%eax'); op('setcc', 'cmpl %%edx,%%eax\n setb {m}')
op('mov32_store', 'movl %%eax, {m}'); op('mov16_store', 'movw %%ax, {m}'); op('mov8_store', 'movb %%al, {m}'); op('mov8h_store', 'movb %%ah, {m}')
op('mov32_imm', 'movl $0xcafebabe, {m}'); op('mov16_imm', 'movw $0xbeef, {m}'); op('mov8_imm', 'movb $0x5a, {m}')
op('movnti', 'movnti %%eax, {m}')
op('push_m', 'pushl {m}\n popl %%eax'); op('pop_m', 'pushl %%eax\n popl {m}'); op('push16_m', 'pushw {m}\n popw %%ax'); op('pop16_m', 'pushw %%ax\n popw {m}')
op('call_m', 'pushl %%edx\n movl {m}, %%edx\n popl %%edx')
op('xchg32', 'xchgl %%eax, {m}'); op('xchg16', 'xchgw %%ax, {m}'); op('xchg8', 'xchgb %%al, {m}')
for o in ['add','or','and','sub','xor','adc','sbb']:
    op('lock_'+o, 'lock '+o+'l %%eax, {m}', F); op('lock_'+o+'i', 'lock '+o+'l $5, {m}', F); op('lock_'+o+'16', 'lock '+o+'w %%ax, {m}', F)
op('lock_inc', 'lock incl {m}', 0x8d4); op('lock_dec16', 'lock decw {m}', 0x8d4); op('lock_neg', 'lock negl {m}', F); op('lock_not', 'lock notl {m}')
op('lock_xadd', 'lock xaddl %%eax, {m}', F); op('lock_xadd16', 'lock xaddw %%ax, {m}', F)
op('cmpxchg_ne', 'lock cmpxchgl %%edx, {m}', F); op('cmpxchg_eq', 'movl {m}, %%eax\n lock cmpxchgl %%edx, {m}', F); op('cmpxchg16', 'lock cmpxchgw %%dx, {m}', F)
op('cmpxchg_nolock', 'cmpxchgl %%edx, {m}', F); op('cmpxchg8b', 'pushl %%ebx\n movl $0x01020304,%%ebx\n lock cmpxchg8b {m}\n popl %%ebx', 0x40)
op('lock_bts', 'lock btsl $9, {m}', 1); op('lock_btr', 'lock btrl $9, {m}', 1); op('lock_btc', 'lock btcl $9, {m}', 1)
# MMX
for o, a in [('movd_mm_load','movd {m}, %%mm0'),('movq_mm_load','movq {m}, %%mm0'),('paddb_m','paddb {m}, %%mm0'),('pmullw_m','pmullw {m}, %%mm0'),
             ('punpcklbw_m','punpcklbw {m}, %%mm0'),('punpckhbw_m','punpckhbw {m}, %%mm0'),('pshufw_m','pshufw $0x1b, {m}, %%mm0'),('pxor_m','pxor {m}, %%mm0'),
             ('movd_mm_store','movd %%mm0, {m}'),('movq_mm_store','movq %%mm0, {m}'),('movntq','movntq %%mm0, {m}'),('pinsrw_mm','pinsrw $2, {m}, %%mm0'),('psllw_m','psllw {m}, %%mm0')]:
    op(o, a)
# SSE
for o, a in [('movd_x_load','movd {m}, %%xmm0'),('movq_x_load','movq {m}, %%xmm0'),('movss_load','movss {m}, %%xmm0'),('movsd_load','movsd {m}, %%xmm0'),
             ('movups_load','movups {m}, %%xmm0'),('movupd_load','movupd {m}, %%xmm0'),('movdqu_load','movdqu {m}, %%xmm0'),('lddqu','lddqu {m}, %%xmm0'),
             ('movlps_load','movlps {m}, %%xmm0'),('movhps_load','movhps {m}, %%xmm0'),('movlpd_load','movlpd {m}, %%xmm0'),('movhpd_load','movhpd {m}, %%xmm0'),
             ('movddup','movddup {m}, %%xmm0'),
             ('addss','addss {m}, %%xmm0'),('addsd','addsd {m}, %%xmm0'),('mulss','mulss {m}, %%xmm0'),('divsd','divsd {m}, %%xmm0'),('minss','minss {m}, %%xmm0'),
             ('sqrtsd','sqrtsd {m}, %%xmm0'),('cvtss2sd','cvtss2sd {m}, %%xmm0'),('cvtsd2ss','cvtsd2ss {m}, %%xmm0'),('cvtsi2ss','cvtsi2ss {m}, %%xmm0'),
             ('cvtsi2sd','cvtsi2sdl {m}, %%xmm0'),('cvttss2si','cvttss2si {m}, %%eax'),('cvtsd2si','cvtsd2si {m}, %%eax'),('cvtdq2pd','cvtdq2pd {m}, %%xmm0'),
             ('cvtps2pd','cvtps2pd {m}, %%xmm0'),('cvtpi2ps','cvtpi2ps {m}, %%xmm0'),('cvtps2pi','cvtps2pi {m}, %%mm0'),('pinsrw_x','pinsrw $5, {m}, %%xmm0'),
             ('movd_x_store','movd %%xmm0, {m}'),('movq_x_store','movq %%xmm0, {m}'),('movss_store','movss %%xmm0, {m}'),('movsd_store','movsd %%xmm0, {m}'),
             ('movups_store','movups %%xmm0, {m}'),('movupd_store','movupd %%xmm0, {m}'),('movdqu_store','movdqu %%xmm0, {m}'),
             ('movlps_store','movlps %%xmm0, {m}'),('movhps_store','movhps %%xmm0, {m}'),('movlpd_store','movlpd %%xmm0, {m}'),('movhpd_store','movhpd %%xmm0, {m}')]:
    op(o, a)
op('comiss', 'comiss {m}, %%xmm0', F); op('ucomisd', 'ucomisd {m}, %%xmm0', F); op('ldmxcsr', 'stmxcsr 0(%%edi)\n ldmxcsr 0(%%edi)\n stmxcsr {m}')
# x87 (st0 loaded before, stored after)
for o, a in [('fld32','fstp %%st(0)\n flds {m}'),('fld64','fstp %%st(0)\n fldl {m}'),('fld80','fstp %%st(0)\n fldt {m}'),('fild16','fstp %%st(0)\n filds {m}'),
             ('fild32','fstp %%st(0)\n fildl {m}'),('fild64','fstp %%st(0)\n fildll {m}'),('fadd32','fadds {m}'),('fmul64','fmull {m}'),('fsub32','fsubs {m}'),('fdivr64','fdivrl {m}'),
             ('fiadd16','fiadds {m}'),('fiadd32','fiaddl {m}'),('fcom32','fcoms {m}\n fnstsw %%ax'),('fcomp64','fld %%st(0)\n fcompl {m}\n fnstsw %%ax'),('ficom16','ficoms {m}\n fnstsw %%ax'),
             ('fst32','fsts {m}'),('fst64','fstl {m}'),('fstp32','fld %%st(0)\n fstps {m}'),('fstp64','fld %%st(0)\n fstpl {m}'),('fstp80','fld %%st(0)\n fstpt {m}'),
             ('fist16','fists {m}'),('fist32','fistl {m}'),('fistp64','fld %%st(0)\n fistpll {m}'),('fisttp32','fld %%st(0)\n fisttpl {m}'),('fisttp64','fld %%st(0)\n fisttpll {m}'),
             ('fnstcw','fnstcw {m}'),('fldcw','fnstcw 0(%%edi)\n movw 0(%%edi), %%ax\n movw %%ax, {m}\n fldcw {m}'),('fnstsw_m','fnstsw {m}'),
             ('fild64_fistp64','fildll {m}\n fistpll {m}'),('fld64_fstp64','fldl {m}\n fstpl {m}'),('fld80_fstp80','fldt {m}\n fstpt {m}'),('fld32_fstp32','flds {m}\n fstps {m}'),
             ('fbld','fstp %%st(0)\n fbld {m}'),('fbstp','fld %%st(0)\n fbstp {m}')]:
    op(o, a)
op('movq_copy', 'movq {m}, %%mm0\n movq %%mm0, {m}'); op('movdqu_copy', 'movdqu {m}, %%xmm0\n movdqu %%xmm0, {m}')
op('mov_copy', 'movl {m}, %%eax\n movl %%eax, {m}')

for o in ['inc','dec','neg','not']:
    for z in 'bw':
        op(o+z, o+z+' {m}', {'inc':0x8d4,'dec':0x8d4,'neg':F,'not':0}[o])
op('inc_l_lock8', 'lock incb {m}', 0x8d4)
for o in ['shl','shr','sar','rol','ror','rcl','rcr']:
    for z in 'bwl':
        op(o+z+'_1', o+z+' $1, {m}', 1); op(o+z+'_cl', 'movl %%ecx,%%esi\n movb $5,%%cl\n'.replace('movb $5,%%cl\n','')+o+z+' $3, {m}', 1)
for z in 'bw':
    op('xadd'+z, 'lock xadd'+z+' %%'+('al' if z=='b' else 'ax')+', {m}', F); op('cmpxchg_'+z, 'lock cmpxchg'+z+' %%'+('dl' if z=='b' else 'dx')+', {m}', F)
for o in ['add','or','adc','sbb','and','sub','xor','cmp']:
    op(o+'8_rm', o+'b {m}, %%al', F); op(o+'8_mr', o+'b %%al, {m}', F); op(o+'16_mi', o+'w $0x1234, {m}', F); op(o+'8_rmh', o+'b {m}, %%ah', F)
op('mul8', 'mulb {m}', 0x801); op('mul16', 'mulw {m}', 0x801); op('imul16', 'imulw {m}, %%ax', 0x801); op('imul8', 'imulb {m}', 0x801)
op('test8', 'testb $0x5a, {m}', 0x8c5); op('test16', 'testw $0x5a5a, {m}', 0x8c5); op('popcnt', 'popcntl {m}, %%eax', 0x40); op('popcnt16', 'popcntw {m}, %%ax', 0x40)
op('lea_nop', 'nopl {m}\n movl {m}, %%eax'); op('bt_reg_big', 'andl $127, %%edx\n btl %%edx, {m}', 1); op('bts_reg_big', 'andl $127, %%edx\n btsl %%edx, {m}', 1)
for o in ['movbel']:
    op('movbe_load', 'movbel {m}, %%eax'); op('movbe_store', 'movbel %%eax, {m}')
op('crc32', 'crc32l {m}, %%eax'); op('crc32b', 'crc32b {m}, %%eax')
op('pextrd', 'pextrd $1, %%xmm0, {m}'); op('pextrb', 'pextrb $3, %%xmm0, {m}'); op('pextrw', 'pextrw $3, %%xmm0, {m}'); op('extractps', 'extractps $2, %%xmm0, {m}')
op('pinsrd', 'pinsrd $2, {m}, %%xmm0'); op('pinsrb', 'pinsrb $7, {m}, %%xmm0'); op('insertps', 'insertps $0x10, {m}, %%xmm0')
for o in ['pmovzxbw','pmovzxbd','pmovzxbq','pmovzxwd','pmovsxwd','pmovsxdq','pmovsxbw']:
    op(o, o+' {m}, %%xmm0')
for o in ['movaps','movapd','movdqa','addps','mulpd','andps','orps','xorpd','paddd','paddb','psubw','pmullw','pmulld','pand','por','pxor','punpcklbw','punpckhdq','punpcklqdq',
          'packuswb','cvtdq2ps','cvtps2dq','cvttpd2dq','minps','sqrtps','unpcklps','pshufb','phaddd','pabsw','pcmpeqb','psrld','psllq','haddps','addsubpd','pavgb','psadbw','pmaddwd','movntdqa']:
    op(o+'_x128', o+' {m}, %%xmm0', align=16)
op('pshufd', 'pshufd $0x1b, {m}, %%xmm0', align=16); op('shufps', 'shufps $0x4e, {m}, %%xmm0', align=16); op('cmpps', 'cmpps $1, {m}, %%xmm0', align=16)
op('pshufhw', 'pshufhw $0x1b, {m}, %%xmm0', align=16); op('palignr', 'palignr $5, {m}, %%xmm0', align=16); op('pblendw', 'pblendw $0x5a, {m}, %%xmm0', align=16); op('roundps', 'roundps $1, {m}, %%xmm0', align=16)
for o in ['movaps','movapd','movdqa','movntps','movntdq']:
    op(o+'_store', o+' %%xmm0, {m}', align=16)

# addressing forms: name, operand, base register = address - off
forms = [('reg', '(%%ecx)', 0)]
for d in [1, -1, 8, 127, -128, 0xf8, 0xfc, 0xfe, 0xff, 0x100, 0x101, -0xff, -0x100, -0x101, 0x3f8, 0xffc, 0x1000, -0x1000, 0x7ff8, 0xffe, 0xfff, 0x1ffe, 0x1ff8, 0x1ffc, 0x3ffc, 0x3ff8, 0x3ffe, 0x4000, 0x4008, 0x7ffc, 0x8000, 0xfff0, 0xfff8, 0x10000]:
    forms.append(('d%+d' % d, '%d(%%%%ecx)' % d, d))
forms += [('sib', '(%%ecx,%%ebx,4)', 0x40), ('sib+252', '252(%%ecx,%%ebx,4)', 0x40 + 252), ('sib-4', '-4(%%ecx,%%ebx,4)', 0x3c)]

out = ['#include <windows.h>', '#include <stdio.h>', '#include <string.h>', '#include "unal.h"']
open('nf.h','w').write('#define NF %d\n' % len(forms))
names = []
for i, (name, asm, flags, pre, post, align) in enumerate(ops):
    for j, (fname, operand, off) in enumerate(forms):
        ebx = 'movl $0x10, %%ebx\n' if 'ebx' in operand else ''
        body = asm.replace('{m}', operand)
        if 'ebx' in operand and ('%%ebx' in asm.replace('{m}', '') or 'cmpxchg8b' in asm):
            body = None
        if body is None: continue
        mmx = '%%mm0' in body
        code = ('pushl %%ebp\n movl %%eax, %%edi\n movups 16(%%edi), %%xmm0\n fninit\n' + (' movq 8(%%edi), %%mm0\n' if mmx else ' fldt 32(%%edi)\n')
                + ebx + ' movl 0(%%edi), %%eax\n movl 4(%%edi), %%edx\n clc\n pushl $0x202\n popfl\n' + body +
                '\n pushfl\n popl 48(%%edi)\n movl %%eax, 0(%%edi)\n movl %%edx, 4(%%edi)\n movups %%xmm0, 16(%%edi)\n' + (' movq %%mm0, 8(%%edi)\n emms\n' if mmx else ' fstpt 32(%%edi)\n') + ' popl %%ebp')
        esc = code.replace('\\', '\\\\').replace('\n', '\\n')
        out.append('static __attribute__((noinline)) void o%d_%d(struct st *s, unsigned char *p) { unsigned long a = (unsigned long)s, c = (unsigned long)p - (%d); '
                   '__asm__ volatile("%s" : "+a"(a), "+c"(c) : : "ebx", "edx", "esi", "edi", "memory", "cc"); }' % (i, j, off, esc))
    names.append(name)
out.append('typedef void (*fn)(struct st *, unsigned char *);')
out.append('const int nops = %d, nforms = %d;' % (len(ops), len(forms)))
out.append('const char *const opnames[] = {%s};' % ', '.join('"%s"' % n for n in names))
out.append('const char *const formnames[] = {%s};' % ', '.join('"%s"' % f[0] for f in forms))
out.append('const unsigned opalign[] = {%s};' % ', '.join(str(o[5]) for o in ops))
out.append('const unsigned opflags[] = {%s};' % ', '.join(str(o[2]) for o in ops))
rows = []
for i, (name, asm, *_r) in enumerate(ops):
    cells = []
    for j, (fname, operand, off) in enumerate(forms):
        bad = 'ebx' in operand and ('%%ebx' in asm.replace('{m}', '') or 'cmpxchg8b' in asm)
        cells.append('0' if bad else 'o%d_%d' % (i, j))
    rows.append('{%s}' % ','.join(cells))
out.append('const fn table[%d][%d] = {%s};' % (len(ops), len(forms), ',\n'.join(rows)))
print('\n'.join(out))
