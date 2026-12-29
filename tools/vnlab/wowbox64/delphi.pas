{ What a Delphi program does: SysUtils exceptions, packed records, strings, Move, threads, window thunks.
  Prints one line per check that fails and "dlp: PASS" or "dlp: FAIL n". Not built by CI: compile with Free Pascal for
  i386-win32 (fpc -O2 delphi.pas); it needs oleaut32.dll in the prefix. }
program dlp;
{$mode delphi}{$H+}{$APPTYPE CONSOLE}
uses Windows, SysUtils, Classes, Math;
type
  TRec = packed record b: Byte; w: Word; i: Integer; q: Int64; s: Single; d: Double; e: Extended; c: Currency; p: Pointer; t: Byte; end;
  TObj = class
    n: Integer; name: string;
    function Msg(h: HWND; m: UINT; wp: WPARAM; lp: LPARAM): LRESULT;
  end;
var fails: LongInt = 0;

procedure Check(ok: Boolean; const what: string);
begin
  if ok then Exit;
  if InterlockedIncrement(fails) < 40 then begin WriteLn('BAD ', what); Flush(Output); end;
end;

procedure Records(seed: Integer);
var a: array[0..99] of TRec; i, k: Integer; sumi, sumq: Int64; sumd: Double; sume: Extended; o: TRec;
begin
  for k := 1 to 40 do begin
    for i := 0 to 99 do begin
      a[i].b := i; a[i].w := i * 7 + k;
      a[i].i := i * 1000003 + seed; a[i].q := Int64(i) * $123456789 + k; a[i].s := i + 0.5; a[i].d := i * 1.25 + k;
      a[i].e := i * 2.5 + seed; a[i].c := i + 0.0125; a[i].p := @a[i]; a[i].t := 255 - i;
    end;
    sumi := 0; sumq := 0; sumd := 0; sume := 0;
    for i := 0 to 99 do begin
      o := a[i];
      Inc(sumi, o.i); Inc(sumq, o.q); sumd := sumd + o.s + o.d; sume := sume + o.e + o.c;
      Check((o.p = @a[i]) and (o.t = 255 - i) and (o.b = i) and (o.w = Word(i * 7 + k)), 'record field ' + IntToStr(i));
      Inc(a[i].i); Inc(a[i].w, 3); a[i].d := a[i].d * 2; Check((a[i].i = o.i + 1) and (a[i].w = Word(o.w + 3)) and (a[i].d = o.d * 2), 'record update ' + IntToStr(i));
    end;
    Check(sumi = Int64(4950) * 1000003 + 100 * Int64(seed), 'sum i ' + IntToStr(sumi));
    Check(sumq = Int64(4950) * $123456789 + 100 * k, 'sum q');
    Check(Abs(sumd - (4950 + 50 + 4950 * 1.25 + 100 * k)) < 1e-6, 'sum d');
    Check(Abs(sume - (4950 * 2.5 + 100 * seed + 4950 + 1.25)) < 1e-6, 'sum e ' + FloatToStr(sume));
  end;
end;

procedure Moves;
var src, dst: array[0..1023] of Byte; n, so, d, i: Integer; ok: Boolean;
begin
  for i := 0 to 1023 do src[i] := i * 13 + 5;
  for n := 0 to 140 do
    for so := 0 to 17 do
      for d := 0 to 3 do begin
        FillChar(dst, 400, $EE);
        Move(src[so], dst[d * 5 + 1], n);
        ok := CompareMem(@src[so], @dst[d * 5 + 1], n) and (dst[d * 5] = $EE) and (dst[d * 5 + 1 + n] = $EE);
        Check(ok, Format('move n=%d s=%d d=%d', [n, so, d]));
        Move(dst[d * 5 + 1], dst[d * 5 + 1 + so], n);   { overlapping }
        Check(CompareMem(@src[so], @dst[d * 5 + 1 + so], n), Format('move overlap n=%d s=%d', [n, so]));
      end;
end;

procedure Exceptions(seed: Integer);
var o: TObj; i, z, caught: Integer; x: Extended; p: PInteger; s, keep: string; r: TRec; arr: array of Integer;
begin
  keep := '';
  for i := 0 to 299 do begin
    caught := 0; x := 1.5 + i + seed; s := 'item ' + IntToStr(i); r.q := Int64(i) shl 33 + seed; r.e := x;
    o := nil;
    try
      try
        keep := s + keep; if Length(keep) > 200 then SetLength(keep, 50);
        o.n := r.i;   { nil object }
      finally
        Inc(caught);
      end;
    except
      on E: EAccessViolation do Inc(caught, 10);
      on E: Exception do Check(False, 'nil object raised ' + E.ClassName + ' ' + E.Message);
    end;
    Check(caught = 11, 'nil object caught=' + IntToStr(caught));
    Check((s = 'item ' + IntToStr(i)) and (x = 1.5 + i + seed) and (r.e = x) and (r.q = Int64(i) shl 33 + seed), 'state after AV');
    caught := 0; p := Pointer(PtrUInt(i and 63));
    try caught := p^; caught := -1; except on E: EAccessViolation do caught := 1; on E: Exception do Check(False, 'nil read raised ' + E.ClassName + ' ' + E.Message); end;
    Check(caught = 1, 'nil read');
    z := i - i;
    try caught := i div z; caught := -1; except on E: EDivByZero do caught := 2; on E: Exception do Check(False, 'div raised ' + E.ClassName); end;
    Check(caught = 2, 'div by zero');
    try raise Exception.CreateFmt('n=%d', [i]); except on E: Exception do Check(E.Message = 'n=' + IntToStr(i), 'raise'); end;
    try StrToInt('12x' + s); Check(False, 'StrToInt'); except on E: EConvertError do ; end;
    SetLength(arr, i mod 50 + 1); arr[High(arr)] := i; Check(arr[i mod 50] = i, 'dyn array');
    Check(Format('%s|%d|%.3f', [s, i, i / 8]) = s + '|' + IntToStr(i) + '|' + FormatFloat('0.000', i / 8), 'format');
  end;
end;

function TObj.Msg(h: HWND; m: UINT; wp: WPARAM; lp: LPARAM): LRESULT;
begin
  if m = WM_USER then begin Inc(n, wp); Result := n + lp; end
  else Result := DefWindowProc(h, m, wp, lp);
end;

function WndThunk(self: TObj; h: HWND; m: UINT; wp: WPARAM; lp: LPARAM): LRESULT; stdcall;
begin Result := self.Msg(h, m, wp, lp); end;

{ like MakeObjectInstance: a stub in a writable and executable block that inserts the object and jumps on }
function MakeThunk(mem: PByte; index: Integer; self: TObj): Pointer;
var p: PByte;
begin
  p := mem + index * 19 + 1;
  p[0] := $58;                                                   { pop eax: return address }
  p[1] := $68; PLongWord(p + 2)^ := LongWord(self);              { push self }
  p[6] := $50;                                                   { push eax }
  p[7] := $B8; PLongWord(p + 8)^ := LongWord(@WndThunk);         { mov eax, WndThunk }
  p[12] := $FF; p[13] := $E0;                                    { jmp eax }
  Result := p;
end;

type
  TWorker = class(TThread)
    id: Integer;
    procedure Execute; override;
  end;

procedure TWorker.Execute;
var mem: PByte; o: array[0..7] of TObj; h: array[0..7] of HWND; i, k, want: Integer; m: TMsg;
begin
  mem := VirtualAlloc(nil, 4096, MEM_COMMIT, PAGE_EXECUTE_READWRITE);
  for i := 0 to 7 do begin
    o[i] := TObj.Create; o[i].name := 'win' + IntToStr(i);
    h[i] := CreateWindow('STATIC', 'x', 0, 0, 0, 10, 10, HWND(-3), 0, HInstance, nil);
    SetWindowLong(h[i], GWL_WNDPROC, LongInt(MakeThunk(mem, i, o[i])));
  end;
  for k := 1 to 150 do begin
    for i := 0 to 7 do begin
      want := o[i].n + k;
      Check(SendMessage(h[i], WM_USER, k, i) = want + i, 'thunk message');
      PostMessage(h[i], WM_USER, 1, 0);
    end;
    while PeekMessage(m, 0, 0, 0, PM_REMOVE) do DispatchMessage(m);
    { one more thunk written while the others are in use, data written beside the code }
    MakeThunk(mem, 8 + k mod 100, o[k mod 8]);
    PLongWord(mem + 4000 + k mod 17)^ := k;
    for i := 0 to 7 do Check(o[i].name = 'win' + IntToStr(i), 'name');
  end;
  for i := 0 to 7 do begin
    Check(o[i].n = 150 * 151 div 2 + 150, 'thunk total ' + IntToStr(o[i].n));
    DestroyWindow(h[i]); o[i].Free;
  end;
  Records(id); Exceptions(id * 1000);
end;

var w: array[0..3] of TWorker; i: Integer;
begin
  WriteLn('records'); Flush(Output); Records(7);
  WriteLn('moves'); Flush(Output); Moves;
  WriteLn('exceptions'); Flush(Output); Exceptions(0);
  WriteLn('threads, windows'); Flush(Output);
  for i := 0 to 3 do begin w[i] := TWorker.Create(True); w[i].id := i; w[i].Start; end;
  for i := 0 to 3 do begin w[i].WaitFor; Check(w[i].FatalException = nil, 'thread exception'); w[i].Free; end;
  if fails = 0 then WriteLn('dlp: PASS 0') else WriteLn('dlp: FAIL ', fails);
  if fails <> 0 then Halt(1);
end.
