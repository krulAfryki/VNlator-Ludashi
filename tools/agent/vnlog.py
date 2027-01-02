#!/usr/bin/env python3
"""Fast triage digest for huge VNlator game logs (winlator/logs/<game>/*.txt).

Streams a file line by line (errors ignored), never reads it whole, bounds per-line work
and prints a compact summary: file facts, header/config, message boxes and process
lifecycle, performance samples, normalised error/warn/fixme/trace histogram, notable
crash/missing-DLL/media/graphics/font signals and the last distinct non-spam lines.
For several files a short cross-file comparison is appended.

Stdlib only; works in Termux. No network, no file writes.
"""
import argparse
import codecs
import json
import os
import re
import sys
from collections import OrderedDict, deque

MAX_ANALYZE = 600          # chars kept per line for analysis (rest of a huge line skipped)
MAX_READ = MAX_ANALYZE * 2 + 1
MAX_EXAMPLE = 220
MAX_TEMPLATES = 8000       # error/warn/fixme/trace templates kept per file
MAX_GROUP_TEMPLATES = 250  # templates kept per notable group
MAX_FILE_BYTES = 512 * 1024 * 1024
DEFAULT_CAP = 200
FULL_CAP = 600

SECTIONS = ("files", "header", "windows", "perf", "errors", "notable", "tail")
DEFAULT_SECTIONS = list(SECTIONS)

WINE_LEVELS = (
    ("err:", "err"),
    ("warn:", "warn"),
    ("fixme:", "fixme"),
    ("trace:", "trace"),
)

MEDIA_CHANNELS = frozenset((
    "quartz", "strmbase", "amstream", "dmo", "msdmo", "wmvcore", "wmadec", "wmvdec",
    "winedmo", "mfplat", "mf", "mfreadwrite", "mfmediaengine", "msacm", "msvideo",
    "avifile", "mci", "mciavi", "mciqtz", "evr", "winegstreamer", "gstreamer",
))
AUDIO_CHANNELS = frozenset((
    "dsound", "mmdevapi", "winmm", "wave", "winealsa", "winepulse", "wineoss",
    "coreaudio", "dmime", "dmusic", "dmsynth", "midi", "msacm32",
))
GRAPHICS_CHANNELS = frozenset((
    "ddraw", "d3d", "d3d8", "d3d9", "d3d10", "d3d11", "d3d12", "dxgi", "wined3d",
    "wined3d_cs", "vkd3d", "vulkan", "d3dcompiler",
))
# Noisy trace functions (same idea as VnLogFilter.NOISE); never useful in a tail.
NOISE_FUNCTIONS = frozenset((
    "wg_parser_get_next_read_offset", "DDRAW_dump_members", "ExpandEnvironmentStringsW",
    "ExpandEnvironmentStringsA", "GetEnvironmentVariableW", "GetEnvironmentVariableA",
    "NtQueryInformationProcess", "StdMediaSample2_AddRef", "StdMediaSample2_Release",
    "StdMediaSample2_GetPointer", "SystemClockImpl_GetTime", "MediaEvent_GetEvent",
))
NOISE_CHANNELS = frozenset(("reg", "loaddll"))

INTERESTING_ENV = frozenset((
    "WINEDEBUG", "LC_ALL", "LANG", "FEX_SMCCHECKS", "BOX64_DYNAREC_STRONGMEM",
    "BOX64_DYNAREC_SAFEFLAGS", "BOX64_DYNAREC_BIGBLOCK", "BOX64_DYNAREC_CALLRET",
    "BOX64_DYNAREC_WAIT", "BOX64_LOG", "DXVK_LOG_LEVEL", "VKD3D_DEBUG", "GST_DEBUG",
    "WINEESYNC", "WINEFSYNC",
))

HEADER_EXACT_PREFIXES = (
    "[vn] ", "[locale]", "[patches]", "[start]", "[protect]", "[patchdll]", "[fonts]",
    "[vnlog]", "[text]",
)
VNDEBUG_DROP = (
    "env ", "file ", "game dll", "movie file", "container ", "shortcut", "exe imports",
)

NONE_TS = None

# --- regexes (only run on relevant lines, not every line) ---
FIELD_RE = re.compile(r"(?:^|\s)([A-Za-z_][A-Za-z0-9_]*)=(.*?)(?=\s+[A-Za-z_][A-Za-z0-9_]*=|$)")
RE_NUM = re.compile(
    r"(?<![A-Za-z0-9_])(?:0x[0-9A-Fa-f]+|[0-9][0-9A-Fa-f]*(?:\.[0-9]+)*)(?![A-Za-z0-9_])"
)
RE_WINE = re.compile(
    r"^(?:(\d+\.\d+):)?(?:[0-9a-fA-F]{4}:[0-9a-fA-F]{4}:)?"
    r"(err|warn|fixme|trace):([a-z0-9_]+):([A-Za-z0-9_]+)"
)
RE_PERF_T = re.compile(r"^t=(\d+)s total=(\d+)%[^|]*\|(.*)$")
RE_PROC_CPU = re.compile(r"(\S+) (\d+)%")
RE_THREAD_CPU = re.compile(r"(\S+) (\d+)%;")
RE_GROUP_RAW = re.compile(
    r"DXVK|vkd3d|VK_ERROR|Vulkan|vulkan|winegstreamer|wine: Unhandled|Unhandled exception|"
    r"Unhandled page fault|EXCEPTION_|virtual_setup_exception|setjmp cookie mismatch|"
    r"stack overflow|out of memory|OutOfMemory|access violation|SIGSEGV|segfault|"
    r"noexec|WaitForSingleObject|failed to load|Failed to load|vnscreen:|vnfont:|"
    r"FEX|BOX64|Box64|GST|gst| WARN | ERROR "
)
RE_DXVK_HEAD = re.compile(r"^(info|warn|err):\s+(DXVK|vkd3d):\s*(.*)$")


# --------------------------------------------------------------------------- helpers

def _line_ts(s):
    """First timestamp token of a line: Wine '761.129:', ISO-ish date or [..]."""
    c = s[0]
    if c.isdigit():
        j = s.find(".", 0, 12)
        if j > 0 and j + 1 < len(s) and s[j + 1].isdigit():
            k = s.find(":", j + 1, 28)
            if k > 0:
                return s[:k]
        if len(s) >= 19 and s[4] == "-" and s[7] == "-" and s[10] in " T":
            return s[:19]
    elif c == "[":
        k = s.find("]", 1, 30)
        if k > 1 and s[1:k][:1].isdigit():
            return s[:k + 1]
    return NONE_TS


_LEVEL_SET = frozenset(("err", "warn", "fixme", "trace"))


def parse_wine(s):
    """Parse '[time:][pid:tid:]level:channel:function message'.

    Returns (level, channel, function, msg_start, timestamp) or None.
    """
    if s[:1].isdigit():
        # Fast path for the full-debug format '761.129:0020:0024:err:module:fn msg'.
        p = s.split(":", 5)
        if len(p) == 6:
            ts, pid, tid, lv, ch, rest = p
            if (lv in _LEVEL_SET and len(pid) == 4 and len(tid) == 4 and
                    pid.isascii() and tid.isascii() and pid.isalnum() and tid.isalnum()
                    and "." in ts and ts[:1].isdigit() and ch and rest):
                sp = rest.find(" ")
                if sp < 0:
                    fn = rest
                    if not fn:
                        return None
                    ms = len(s)
                else:
                    fn = rest[:sp]
                    if not fn:
                        return None
                    ms = len(s) - len(rest) + sp + 1
                return lv, ch, fn, ms, ts
    m = RE_WINE.match(s)
    if m is None:
        return None
    g = m.groups()
    end = m.end()
    ms = end + 1 if (end < len(s) and s[end] == " ") else end
    return g[1], g[2], g[3], ms, g[0]


_NORM_CACHE = {}
_NORM_CACHE_MAX = 40000


def normalize_message(msg):
    """Collapse addresses, numbers, line/column numbers and bracketed times to #.

    Quoted strings (paths, DLL names, window titles) are kept. Exception 'code=...' kept.
    Exact repeats are cached (bounded) because filtered logs still repeat lines.
    """
    if len(msg) > 300:
        msg = msg[:300]
    cached = _NORM_CACHE.get(msg)
    if cached is not None:
        return cached
    if '"' in msg:
        parts = msg.split('"')
        for idx in range(0, len(parts), 2):
            parts[idx] = _norm_unquoted(parts[idx])
        out = '"'.join(parts)
    else:
        out = _norm_unquoted(msg)
    if len(out) > 260:
        out = out[:260]
    if len(_NORM_CACHE) < _NORM_CACHE_MAX:
        _NORM_CACHE[msg] = out
    return out


def _num_sub(m):
    s = m.string
    i = m.start()
    if i >= 5 and s[i - 5:i] == "code=":
        return m.group(0)
    tok = m.group(0)
    return "0x#" if tok.startswith("0x") else "#"


def _norm_unquoted(s):
    if not s:
        return s
    if "code=" in s:
        return RE_NUM.sub(_num_sub, s)
    return RE_NUM.sub("#", s)


def _key_text(key):
    if isinstance(key, tuple):
        return "%s:%s:%s %s" % key
    return key


def extract_wide(s, start=0, limit=200):
    """First L"..." in s from start, with Wine \\xxxx escapes decoded."""
    idx = s.find('L"', start)
    if idx < 0:
        return None
    out = []
    i = idx + 2
    n = len(s)
    while i < n and s[i] != '"' and len(out) < limit:
        c = s[i]
        if c == "\\" and i + 5 <= n:
            h = s[i + 1:i + 5]
            if all(ch in "0123456789abcdefABCDEF" for ch in h):
                try:
                    out.append(chr(int(h, 16)))
                except ValueError:
                    pass
                i += 5
                continue
        if c == "\\" and i + 1 < n:
            nxt = s[i + 1]
            if nxt == "n":
                out.append(" ")
            elif nxt == "r":
                pass
            elif nxt == "t":
                out.append(" ")
            else:
                out.append(nxt)
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def parse_fields(text):
    return {m.group(1): m.group(2).strip() for m in FIELD_RE.finditer(text)}


def _short(text, limit=MAX_EXAMPLE):
    if len(text) > limit:
        return text[:limit - 3] + "..."
    return text


def is_binary(path):
    """(binary, encoding) from the first 4 KiB; UTF-16 BOM logs are allowed."""
    with open(path, "rb") as f:
        head = f.read(4096)
    if head.startswith(codecs.BOM_UTF16_LE) or head.startswith(codecs.BOM_UTF16_BE):
        return False, "utf-16"
    if b"\x00" in head:
        return True, None
    if head:
        ctrl = sum(1 for b in head if b < 9 or 13 < b < 32)
        if ctrl / len(head) > 0.3:
            return True, None
    return False, "utf-8"


def new_group_store():
    return OrderedDict()


def add_notable(groups, group, key, lineno, example):
    g = groups.get(group)
    if g is None:
        g = {"lines": 0, "templates": OrderedDict(), "other": 0}
        groups[group] = g
    g["lines"] += 1
    t = g["templates"]
    e = t.get(key)
    if e is not None:
        e[0] += 1
        e[2] = lineno
    elif len(t) < MAX_GROUP_TEMPLATES:
        t[key] = [1, lineno, lineno, _short(example, 190)]
    else:
        g["other"] += 1


# --------------------------------------------------------------------------- scan

def new_result(path, size):
    return {
        "path": path,
        "name": os.path.basename(path),
        "size_bytes": size,
        "size_mb": round(size / (1024.0 * 1024.0), 2),
        "lines": 0,
        "first_ts": None,
        "last_ts": None,
        "truncated": False,
        "truncation_notes": [],
        "log_filter": None,
        "header": {
            "fields": OrderedDict(),
            "vn": OrderedDict(),
            "settings": OrderedDict(),
            "config": OrderedDict(),
            "env": OrderedDict(),
            "exe": OrderedDict(),
            "game_dlls": {"count": 0, "packed": [], "proxy": []},
            "key_lines": [],
            "vnsched": [],
            "vnsched_count": 0,
        },
        "windows": {
            "message_boxes": [],
            "wine_msgbox": OrderedDict(),
            "dialogs": [],
            "vnwin": [],
            "vnwin_total": 0,
            "vnproc": [],
            "vnproc_total": 0,
            "testlab": [],
            "vnsummary": [],
        },
        "perf": {
            "samples": 0,
            "config": OrderedDict(),
            "processes": OrderedDict(),
            "last_processes": [],
            "last_samples": [],
            "expected": [],
            "missing_expected": [],
            "frames": None,
            "peak_thread": None,
            "x11_metrics": 0,
            "vnsched_lines": 0,
            "started": None,
        },
        "errors": {
            "totals": {"err": 0, "warn": 0, "fixme": 0, "trace": 0},
            "templates": OrderedDict(),
            "other_templates": 0,
        },
        "notable": {"groups": OrderedDict()},
        "tail": [],
        "_tail_raw": deque(maxlen=600),
    }


def _wants(sections):
    s = set(sections)
    return {name: (name in s) for name in SECTIONS}


def scan_file(path, sections, opts):
    try:
        size = os.path.getsize(path)
    except OSError as e:
        return None, "cannot stat: %s" % e
    if size > MAX_FILE_BYTES:
        return None, "skipped huge file (%.0f MB)" % (size / (1024.0 * 1024.0))
    try:
        binary, enc = is_binary(path)
    except OSError as e:
        return None, "cannot read: %s" % e
    if binary:
        return None, "skipped binary file"

    want = _wants(sections)
    do_errors = want["errors"]
    do_notable = want["notable"]
    do_windows = want["windows"]
    do_header = want["header"]
    do_perf = want["perf"]
    do_tail = want["tail"]
    res = new_result(path, size)
    hdr = res["header"]
    win = res["windows"]
    perf = res["perf"]
    err = res["errors"]
    groups = res["notable"]["groups"]
    tail_raw = res["_tail_raw"]
    templates = err["templates"]
    totals = err["totals"]
    fields = hdr["fields"]
    vn_fields = hdr["vn"]
    settings = hdr["settings"]
    config = hdr["config"]
    env_fields = hdr["env"]
    exe_fields = hdr["exe"]
    game_dlls = hdr["game_dlls"]
    key_lines = hdr["key_lines"]
    key_seen = set()

    def add_key_line(text, limit=230):
        # Lines mined into structured fields are rendered from those fields instead.
        if text.startswith((
                "[vn] ", "[vndebug] device:", "[vndebug] memory:", "[vndebug] x86 memory order:",
                "[vndebug] panel:", "[vndebug] settings:", "[vndebug] wowbox64",
                "[vndebug] patches:", "[vndebug] exe", "[vndebug] engine:", "[vndebug] fonts:",
        )):
            return
        t = _short(text, limit)
        if t not in key_seen and len(key_lines) < 40:
            key_seen.add(t)
            key_lines.append(t)

    first_ts = None
    last_ts = None
    lineno = 0
    trunc_notes = res["truncation_notes"]
    tail_keep = max(400, opts.tail * 20)
    tail_raw = deque(maxlen=tail_keep)

    try:
        f = open(path, "r", encoding=enc, errors="ignore", buffering=1024 * 1024)
    except OSError as e:
        return None, "cannot open: %s" % e

    with f:
        readline = f.readline
        while True:
            raw_line = readline(MAX_READ)
            if not raw_line:
                break
            if len(raw_line) >= MAX_READ and not raw_line.endswith("\n"):
                # Huge single line: count it once, discard the rest in bounded chunks.
                while True:
                    chunk = readline(1 << 20)
                    if not chunk or chunk.endswith("\n"):
                        break
            lineno += 1
            line = raw_line.rstrip("\r\n")
            if not line:
                continue
            work = line if len(line) <= MAX_ANALYZE else line[:MAX_ANALYZE]

            is_perf_line = False
            wh = None

            if work[0] == "[":
                if work[1:2].isdigit():
                    ts = _line_ts(work)
                    if ts is not None:
                        if first_ts is None:
                            first_ts = ts
                        last_ts = ts
                e = work.find("]", 1, 24)
                tag = work[1:e] if e > 0 else ""
                if tag == "vnperf":
                    is_perf_line = True
                    rest = work[e + 1:].lstrip()
                    if rest.startswith("config:"):
                        fd = parse_fields(rest[7:])
                        for k, v in fd.items():
                            config[k] = v
                    if do_perf:
                        if rest.startswith("config:"):
                            pass
                        elif rest.startswith("t="):
                            perf["samples"] += 1
                            m = RE_PERF_T.match(rest)
                            if m:
                                t_s = m.group(1)
                                total = m.group(2)
                                procs = m.group(3)
                                pairs = RE_PROC_CPU.findall(procs)
                                last_procs = []
                                for pname, cpu in pairs:
                                    cpu = int(cpu)
                                    last_procs.append((pname, cpu))
                                    ent = perf["processes"].get(pname)
                                    if ent is None:
                                        perf["processes"][pname] = {
                                            "count": 1, "last_cpu": cpu, "max_cpu": cpu,
                                            "first_t": int(t_s), "last_t": int(t_s),
                                        }
                                    else:
                                        ent["count"] += 1
                                        ent["last_cpu"] = cpu
                                        if cpu > ent["max_cpu"]:
                                            ent["max_cpu"] = cpu
                                        ent["last_t"] = int(t_s)
                                perf["last_processes"] = last_procs
                                top = " ".join("%s %d%%" % p for p in last_procs[:4])
                                perf["last_samples"].append("t=%ss total=%s%% %s" % (t_s, total, top))
                                if len(perf["last_samples"]) > 3:
                                    perf["last_samples"].pop(0)
                        elif rest.startswith("threads:"):
                            for tname, cpu in RE_THREAD_CPU.findall(rest):
                                cpu = int(cpu)
                                pt = perf["peak_thread"]
                                if pt is None or cpu > pt[1]:
                                    perf["peak_thread"] = (tname, cpu)
                        elif rest.startswith("frames:"):
                            perf["frames"] = _short(rest, 180)
                        elif rest.startswith("started:"):
                            perf["started"] = _short(rest, 120)
                        elif rest.startswith("x11 "):
                            perf["x11_metrics"] += 1
                elif tag == "vndebug":
                    after = work[e + 1:].lstrip()
                    if after.startswith("env "):
                        kv = after[4:]
                        if "=" in kv:
                            k, v = kv.split("=", 1)
                            if k in INTERESTING_ENV or k.startswith(("FEX_", "BOX64_")):
                                if len(env_fields) < 60:
                                    env_fields[k] = _short(v, 140)
                    elif after.startswith("settings:"):
                        fd = parse_fields(after[9:])
                        for k, v in fd.items():
                            settings[k] = v
                        fields["_settings_line"] = _short(work, 230)
                    else:
                        if not after.startswith(VNDEBUG_DROP):
                            add_key_line(work)
                        if after.startswith("device:"):
                            fields["device"] = _short(after[7:].strip(), 140)
                        elif after.startswith("memory:"):
                            fields["memory"] = _short(after[7:].strip(), 140)
                        elif after.startswith("x86 memory order:"):
                            fields["x86_memory_order"] = _short(after[17:].strip(), 140)
                        elif after.startswith("panel:"):
                            fields["panel"] = _short(after[6:].strip(), 100)
                        elif after.startswith("wowbox64"):
                            fields["wowbox64"] = _short(after, 120)
                        elif after.startswith("patches:"):
                            fields["patches_detail"] = _short(after[8:].strip(), 160)
                        elif after.startswith("exe:"):
                            exe_fields["path"] = _short(after[4:].strip(), 180)
                        elif after.startswith("exe pe:"):
                            exe_fields["pe"] = _short(after[7:].strip(), 180)
                        elif after.startswith("exe sections:"):
                            exe_fields["sections"] = _short(after[13:].strip(), 200)
                        elif after.startswith("exe unusual section names:"):
                            val = after[26:].strip()
                            exe_fields["unusual_sections"] = _short(val, 160)
                        elif after.startswith("exe resources"):
                            exe_fields["resources"] = _short(after[13:].strip(), 160)
                        elif after.startswith("engine:"):
                            exe_fields["engine"] = _short(after[7:].strip(), 140)
                        elif after.startswith("fonts:"):
                            fields["fonts"] = _short(after[6:].strip(), 160)
                        elif after.startswith("game dll "):
                            game_dlls["count"] += 1
                            if "(packed)" in after and len(game_dlls["packed"]) < 12:
                                game_dlls["packed"].append(after[9:].split(" ")[0])
                            if "(replaces a Wine DLL" in after and len(game_dlls["proxy"]) < 12:
                                game_dlls["proxy"].append(after[9:].split(" ")[0])
                elif tag == "vn":
                    for k, v in parse_fields(work[e + 1:].lstrip()).items():
                        vn_fields[k] = _short(v, 140)
                elif tag == "vnwin":
                    if do_windows:
                        win["vnwin_total"] += 1
                        if "message box:" in work:
                            text = _short(work.split("message box:", 1)[1].strip(), 180)
                            if text not in win["message_boxes"] and len(win["message_boxes"]) < 12:
                                win["message_boxes"].append(text)
                        elif "dialog " in work:
                            text = _short(work, 180)
                            if text not in win["dialogs"] and len(win["dialogs"]) < 8:
                                win["dialogs"].append(text)
                        elif len(win["vnwin"]) < 12:
                            win["vnwin"].append(_short(work, 190))
                elif tag == "vnproc":
                    interesting = ("no game window" in work or "exit " in work or
                                   "idle" in work or "spinning" in work or
                                   "cpu=" in work or "the game used" in work)
                    if do_windows:
                        win["vnproc_total"] += 1
                        arr = win["vnproc"]
                        if interesting:
                            if len(arr) < 30:
                                arr.append(_short(work, 190))
                        elif " start " in work and sum(1 for x in arr if " start " in x) < 8:
                            arr.append(_short(work, 190))
                    if do_notable and interesting and ("no game window" in work or
                                                            "spinning" in work or "idle" in work):
                        add_notable(groups, "waits", normalize_message(work),
                                    lineno, _short(work, 190))
                elif tag == "vnsummary":
                    if do_windows:
                        if len(win["vnsummary"]) < 60:
                            win["vnsummary"].append(_short(work, 230))
                        if "log lines written=" in work:
                            res["log_filter"] = _short(work, 140)
                elif tag == "vnengine":
                    pass
                elif tag == "vnlog":
                    res["truncated"] = True
                    note = _short(work, 140)
                    if note not in trunc_notes and len(trunc_notes) < 5:
                        trunc_notes.append(note)
                    if do_header:
                        add_key_line(work)
                elif tag in ("start", "protect", "patchdll", "fonts", "locale", "patches", "text"):
                    add_key_line(work)
                    if tag == "patches" and "FAILED" in work and do_notable:
                        add_notable(groups, "app", "patches: " + normalize_message(work),
                                    lineno, _short(work, 180))
                    elif tag in ("locale", "fonts") and do_notable:
                        add_notable(groups, "fonts", normalize_message(work),
                                    lineno, _short(work, 190))
                    elif tag in ("protect", "patchdll") and do_notable:
                        add_notable(groups, "app", normalize_message(work),
                                    lineno, _short(work, 190))
                elif tag == "vnsched":
                    if do_header:
                        hdr["vnsched_count"] += 1
                        line_s = _short(work, 190)
                        if line_s not in hdr["vnsched"] and len(hdr["vnsched"]) < 12:
                            hdr["vnsched"].append(line_s)
                    if do_perf:
                        perf["vnsched_lines"] += 1
                elif tag in ("ddraw", "hud", "crash", "testlab", "vnscreen"):
                    if tag == "testlab":
                        if do_windows and len(win["testlab"]) < 12:
                            tr = _short(work, 190)
                            if tr not in win["testlab"]:
                                win["testlab"].append(tr)
                    if do_notable:
                        if tag == "crash":
                            grp = "crash"
                        elif tag == "ddraw":
                            grp = "graphics"
                        else:
                            grp = "app"
                        add_notable(groups, grp, normalize_message(work), lineno, _short(work, 190))
                else:
                    # Unknown [tag] line: still look for notable raw signals (e.g. [BOX64]).
                    if do_notable and RE_GROUP_RAW.search(work):
                        _raw_notable(work, lineno, groups, None)
            else:
                if work.startswith("config:"):
                    if do_header:
                        fd = parse_fields(work[7:])
                        for k, v in fd.items():
                            config[k] = v
                        add_key_line(work)
                wh = parse_wine(work)
                if wh is not None:
                    sev, ch, fn, msg_start, wts = wh
                    if wts is not None:
                        if first_ts is None:
                            first_ts = wts
                        last_ts = wts
                    norm = None
                    if do_errors:
                        totals[sev] += 1
                        norm = normalize_message(work[msg_start:])
                        key = (sev, ch, fn, norm)
                        ent = templates.get(key)
                        if ent is not None:
                            ent[0] += 1
                        elif len(templates) < MAX_TEMPLATES:
                            display = "%s:%s:%s %s" % (sev, ch, fn, norm)
                            templates[key] = [1, lineno, _short(work, 180), display,
                                              sev, ch, fn, norm]
                        else:
                            err["other_templates"] += 1
                    # message boxes / dialogs from Wine traces
                    if ch == "msgbox":
                        if do_windows:
                            text = extract_wide(work, msg_start, 180)
                            if text is None or not text.strip():
                                text = _short(work[msg_start:], 160)
                            text = _short(text.strip(), 180)
                            if text:
                                ent = win["wine_msgbox"].get(text)
                                if ent is not None:
                                    ent[0] += 1
                                elif len(win["wine_msgbox"]) < 12:
                                    win["wine_msgbox"][text] = [1, lineno]
                    elif ch == "dialog" and do_windows:
                        m = work[msg_start:]
                        if "CAPTION " in m or 'L"Static"' in m:
                            text = extract_wide(work, msg_start, 160)
                            if text and text.strip():
                                t = _short(text.strip(), 170)
                                if t not in win["dialogs"] and len(win["dialogs"]) < 8:
                                    win["dialogs"].append(t)
                    # notable signals
                    if do_notable:
                        grp = _parsed_group(sev, ch, fn, work, msg_start)
                        if grp is not None:
                            if grp == "app":
                                key = normalize_message(work)
                            else:
                                if norm is None:
                                    norm = normalize_message(work[msg_start:])
                                key = (sev, ch, fn, norm)
                            add_notable(groups, grp, key, lineno, work)
                        elif "EXCEPTION_" in work or "virtual_setup_exception" in work:
                            if norm is None:
                                norm = normalize_message(work[msg_start:])
                            add_notable(groups, "crash", (sev, ch, fn, norm),
                                        lineno, work)
                else:
                    if work[0].isdigit():
                        ts = _line_ts(work)
                        if ts is not None:
                            if first_ts is None:
                                first_ts = ts
                            last_ts = ts
                    # Non-Wine lines: DXVK/vkd3d headers & errors, GStreamer, emulator, raw crashes
                    m_dv = RE_DXVK_HEAD.match(work)
                    if m_dv is not None:
                        dv_sev, dv_name, dv_msg = m_dv.group(1), m_dv.group(2), m_dv.group(3)
                        if dv_sev == "info":
                            if do_header:
                                add_key_line(work)
                        else:
                            if do_errors:
                                totals[dv_sev] += 1
                                norm = normalize_message(dv_msg)
                                display = "%s:%s %s" % (dv_sev, dv_name, norm)
                                key = display
                                ent = templates.get(key)
                                if ent is not None:
                                    ent[0] += 1
                                elif len(templates) < MAX_TEMPLATES:
                                    templates[key] = [1, lineno, _short(work, 180),
                                                      display, dv_sev, dv_name, "", norm]
                                else:
                                    err["other_templates"] += 1
                            if do_notable:
                                add_notable(groups, "graphics",
                                            "%s:%s %s" % (dv_sev, dv_name, normalize_message(dv_msg)),
                                            lineno, _short(work, 190))
                    elif do_notable and RE_GROUP_RAW.search(work):
                        _raw_notable(work, lineno, groups, None)
                    if work.startswith("vnscreen:") and do_header:
                        add_key_line(work)

            # tail candidates: drop periodic perf and noisy traces
            if do_tail and not is_perf_line:
                if wh is None:
                    tail_raw.append(work)
                elif wh[2] not in NOISE_FUNCTIONS and not (wh[0] == "trace" and wh[1] in NOISE_CHANNELS):
                    tail_raw.append(work)

    res["lines"] = lineno
    res["first_ts"] = first_ts
    res["last_ts"] = last_ts

    # per-process expected from [vnproc] start / exe path, compare with last perf sample
    if do_perf:
        expected = []
        for l in win["vnproc"] if do_windows else ():
            if " start " in l:
                parts = l.split(" start ", 1)[1].split()
                if parts:
                    name = parts[0].lower()
                    if name not in expected:
                        expected.append(name)
        exe_path = exe_fields.get("path")
        if exe_path:
            base = exe_path.split(" ")[0].replace("\\", "/").rsplit("/", 1)[-1].lower()
            if base and base not in expected:
                expected.insert(0, base)
        perf["expected"] = expected
        last_names = {p[0].lower() for p in perf["last_processes"]}
        perf["missing_expected"] = [n for n in expected if n not in last_names]

    # tail: last N distinct non-spam lines, normalised for dedupe, timestamp kept
    if do_tail:
        tail_out = []
        seen = set()
        for s in reversed(tail_raw):
            wh2 = parse_wine(s)
            if wh2 is not None:
                key = "%s:%s:%s %s" % (wh2[0], wh2[1], wh2[2], normalize_message(s[wh2[3]:]))
            else:
                key = normalize_message(s)
            if key in seen:
                continue
            seen.add(key)
            tail_out.append(_short(s, 220))
            if len(tail_out) >= opts.tail:
                break
        tail_out.reverse()
        res["tail"] = tail_out

    if not do_errors:
        # keep keys present for JSON but empty
        res["errors"]["templates"] = OrderedDict()
    if not do_notable:
        res["notable"]["groups"] = OrderedDict()
    if not do_windows:
        pass
    del res["_tail_raw"]
    return res, None


def _parsed_group(sev, ch, fn, work, msg_start):
    if ch == "seh":
        return "crash"
    if ch == "module":
        if sev in ("warn", "err") or "import_dll" in work or "Failed to load module" in work:
            return "modules"
        return None
    if ch == "file":
        if sev in ("warn", "err"):
            return "files"
        return None
    if ch in MEDIA_CHANNELS:
        return "media"
    if ch in AUDIO_CHANNELS:
        if sev in ("warn", "err"):
            return "audio"
        return None
    if ch in GRAPHICS_CHANNELS:
        if sev in ("warn", "err"):
            return "graphics"
        return None
    if ch == "font":
        if sev in ("warn", "err", "fixme"):
            return "fonts"
        return None
    if "noexec" in work:
        return "files"
    if "EXCEPTION_" in work or "virtual_setup_exception" in work or "stack overflow" in work:
        return "crash"
    if "import_dll" in work or "Failed to load module" in work:
        return "modules"
    if "WaitForSingleObject" in work and ("timeout" in work or "timed out" in work):
        return "waits"
    if "vnfont:" in work or "missing font" in work:
        return "fonts"
    if ch == "sync" and sev in ("warn", "err") and ("WaitForSingleObject" in work or "timeout" in work or "timed out" in work):
        return "waits"
    return None


def _raw_notable(work, lineno, groups, _unused):
    low = None
    example = _short(work, 190)

    def norm():
        return normalize_message(work)

    def get_low():
        nonlocal low
        if low is None:
            low = work.lower()
        return low

    found = []  # (group, key)
    # emulator lines: only errors/faults, not BOX64_LOG info chatter
    is_emu = False
    if "FEX" in work or "BOX64" in work or "Box64" in work or "box64" in work:
        if any(t in get_low() for t in ("error", "segfault", "sigsegv", "access violation",
                                        "unhandled", "fault", "assert", "abort", "crash")):
            is_emu = True
            found.append(("emulator", norm()))
    # crashes / exceptions
    if ("EXCEPTION_" in work or "Unhandled exception" in work or "Unhandled page fault" in work
            or "wine: Unhandled" in work or "virtual_setup_exception" in work
            or "setjmp cookie mismatch" in work or "stack overflow" in work
            or "out of memory" in work or "OutOfMemory" in work):
        found.append(("crash", norm()))
    elif not is_emu and ("access violation" in get_low() or "SIGSEGV" in work or
                         "segfault" in get_low()):
        found.append(("crash", norm()))
    # DXVK / vkd3d raw lines (headers handled elsewhere)
    if "DXVK" in work or "vkd3d" in work:
        if any(t in get_low() for t in ("err:", "warn:", "error", "failed", "fail ")):
            found.append(("graphics", norm()))
    if "VK_ERROR" in work or "Failed to create Vulkan" in work:
        found.append(("graphics", norm()))
    elif "ulkan" in work:
        if "error" in get_low() or "fail" in get_low() or "warn" in get_low():
            found.append(("graphics", norm()))
    # GStreamer lines: 0:00:00.123 ... WARN/ERROR ... (strip time/pid prefix for the key)
    if (len(work) > 11 and work[0].isdigit() and work[4] == ":"
            and (" WARN " in work or " ERROR " in work)):
        idx = work.find(" WARN ")
        if idx < 0:
            idx = work.find(" ERROR ")
        found.append(("media", normalize_message(work[idx + 1:])))
    elif "winegstreamer" in work:
        if "error" in get_low() or "fail" in get_low() or "warn" in get_low():
            found.append(("media", norm()))
    if "noexec" in work:
        found.append(("files", norm()))
    if "failed to load" in work or "Failed to load" in work:
        found.append(("modules", norm()))
    if "vnfont:" in work or "missing font" in work:
        found.append(("fonts", norm()))
    if "vnscreen:" in work:
        found.append(("app", norm()))
    if "WaitForSingleObject" in work:
        if "timeout" in get_low() or "timed out" in get_low() or "time out" in get_low():
            found.append(("waits", norm()))
    if not found:
        return
    seen_g = set()
    for g, key in found:
        if g in seen_g:
            continue
        seen_g.add(g)
        add_notable(groups, g, key, lineno, example)


# --------------------------------------------------------------------------- discovery

def discover(inputs, errors):
    """Expand files/dirs to an ordered list of files (mtime ascending for dirs)."""
    out = []
    seen = set()

    def add_file(p, explicit=False):
        ap = os.path.abspath(p)
        if ap in seen:
            return
        if not os.path.isfile(ap):
            if explicit:
                errors.append("missing or not a file: %s" % p)
            return
        seen.add(ap)
        out.append(ap)

    for inp in inputs:
        if not os.path.exists(inp):
            errors.append("no such file or directory: %s" % inp)
            continue
        if os.path.isdir(inp):
            found = []
            for root, dirs, files in os.walk(inp):
                dirs.sort()
                for name in files:
                    low = name.lower()
                    if not (low.endswith(".txt") or low.endswith(".log")):
                        continue
                    p = os.path.join(root, name)
                    try:
                        st = os.stat(p)
                    except OSError:
                        continue
                    found.append((st.st_mtime, p))
            if not found:
                errors.append("no .txt/.log files in directory: %s" % inp)
            found.sort()
            for _mt, p in found:
                add_file(p)
        else:
            if os.path.getsize(inp) > MAX_FILE_BYTES:
                errors.append("skipped huge file: %s" % inp)
                continue
            add_file(inp, explicit=True)
    return out


# --------------------------------------------------------------------------- render text

GROUP_ORDER = ("crash", "emulator", "modules", "files", "media", "audio",
               "graphics", "fonts", "waits", "app")
GROUP_LABELS = {
    "crash": "crash/exceptions",
    "emulator": "emulator (Box64/FEX)",
    "modules": "missing modules/DLLs",
    "files": "files/paths/noexec",
    "media": "media/movies (DirectShow/MF/GStreamer)",
    "audio": "audio",
    "graphics": "graphics/render (DXVK/wined3d/DirectDraw)",
    "fonts": "fonts/locale",
    "waits": "waits/hangs",
    "app": "app signals (start/patch/advisor/plugin messages)",
}


def render_file_text(res, opts, sections):
    want = _wants(sections)
    full = opts.full
    out = []
    out.append("== %s ==" % res["path"])

    if want["files"]:
        ts_txt = "none"
        if res["first_ts"] or res["last_ts"]:
            ts_txt = "%s .. %s" % (res["first_ts"] or "?", res["last_ts"] or "?")
        out.append("[files] %.2f MB, %d lines, timestamps %s, truncated: %s" % (
            res["size_mb"], res["lines"], ts_txt, "yes" if res["truncated"] else "no"))
        if res["truncation_notes"]:
            out.append("  truncation markers:")
            for n in res["truncation_notes"][:4]:
                out.append("    " + n)
        if res["log_filter"]:
            out.append("  log filter: " + res["log_filter"])

    if want["header"]:
        out.append("[header/config]")
        hdr = res["header"]
        f = hdr["fields"]
        keys = ("device", "memory", "x86_memory_order", "panel", "wowbox64",
                "patches_detail", "fonts")
        shown_fields = 0
        for k in keys:
            if k in f:
                out.append("  %s: %s" % (k, _short(f[k], 180)))
                shown_fields += 1
        if hdr["vn"]:
            parts = ["%s=%s" % (k, _short(v, 90)) for k, v in hdr["vn"].items()]
            out.append("  header: " + " ".join(parts))
            shown_fields += 1
        names = ("emulator", "wine", "box64Preset", "fexPreset", "dxwrapper",
                 "graphicsDriver", "screen", "cpus", "cpuTopology", "nativeX11",
                 "memoryOrder", "vnMediaDebug")
        for label, d in (("settings", hdr["settings"]), ("config", hdr["config"])):
            if d:
                parts = ["%s=%s" % (k, d[k]) for k in names if k in d]
                if not parts:
                    parts = ["%s=%s" % (k, v) for k, v in list(d.items())[:10]]
                out.append("  %s: %s" % (label, _short(" ".join(parts), 230)))
                shown_fields += 1
        ex = hdr["exe"]
        if ex:
            for k in ("engine", "path", "pe", "sections", "unusual_sections", "resources"):
                if k in ex:
                    out.append("  exe %s: %s" % (k, _short(ex[k], 200)))
            shown_fields += 1
        gd = hdr["game_dlls"]
        if gd["count"]:
            parts = ["%d dlls" % gd["count"]]
            if gd["proxy"]:
                parts.append("replaces Wine: " + ",".join(gd["proxy"][:5]))
            if gd["packed"]:
                parts.append("packed: " + ",".join(gd["packed"][:5]))
            out.append("  game " + ", ".join(parts))
            shown_fields += 1
        if hdr["env"]:
            env = hdr["env"]
            names = ("WINEDEBUG", "LC_ALL", "FEX_SMCCHECKS", "BOX64_DYNAREC_STRONGMEM",
                     "BOX64_DYNAREC_SAFEFLAGS", "BOX64_DYNAREC_BIGBLOCK",
                     "BOX64_DYNAREC_CALLRET", "DXVK_LOG_LEVEL", "GST_DEBUG")
            parts = ["%s=%s" % (k, _short(env[k], 60)) for k in names if k in env]
            if not parts:
                parts = ["%s=%s" % (k, _short(v, 50)) for k, v in list(env.items())[:6]]
            out.append("  env: " + _short(" ".join(parts), 230))
            shown_fields += 1
        key_limit = 30 if full else 18
        key_lines = hdr["key_lines"]
        # skip lines already mined as fields? keep key lines (they show exact wording)
        for kl in key_lines[:key_limit]:
            out.append("  " + _short(kl, 230))
        if len(key_lines) > key_limit:
            out.append("  ... %d more header lines" % (len(key_lines) - key_limit))
        if hdr["vnsched"]:
            n = 12 if full else 4
            out.append("  [vnsched] %d lines, first unique:" % hdr["vnsched_count"])
            for l in hdr["vnsched"][:n]:
                out.append("    " + l)
        if not shown_fields and not key_lines:
            out.append("  (no header/config lines found)")

    if want["windows"]:
        out.append("[windows/message boxes/processes]")
        win = res["windows"]
        if win["message_boxes"]:
            out.append("  message boxes (%d unique):" % len(win["message_boxes"]))
            for t in win["message_boxes"][:10]:
                out.append("    - " + t)
        if win["wine_msgbox"]:
            out.append("  wine msgbox lines (%d unique):" % len(win["wine_msgbox"]))
            for text, ent in list(win["wine_msgbox"].items())[:8]:
                out.append("    - %dx %s (line %d)" % (ent[0], text, ent[1]))
        if win["dialogs"]:
            out.append("  dialogs/titles (%d unique):" % len(win["dialogs"]))
            for t in win["dialogs"][:6]:
                out.append("    - " + t)
        if win["vnwin"]:
            out.append("  [vnwin] events (total %d):" % win["vnwin_total"])
            for t in win["vnwin"][: (12 if full else 6)]:
                out.append("    " + t)
        if win["vnproc"]:
            out.append("  [vnproc] (total %d):" % win["vnproc_total"])
            for t in win["vnproc"][: (16 if full else 8)]:
                out.append("    " + t)
        if win["testlab"]:
            out.append("  [testlab] (%d):" % len(win["testlab"]))
            for t in win["testlab"][: (8 if full else 4)]:
                out.append("    " + t)
        if win["vnsummary"]:
            out.append("  [vnsummary] (%d lines):" % len(win["vnsummary"]))
            lim = 40 if full else 16
            for t in win["vnsummary"][:lim]:
                out.append("    " + t)
            if len(win["vnsummary"]) > lim:
                out.append("    ... %d more (--full)" % (len(win["vnsummary"]) - lim))

    if want["perf"]:
        out.append("[perf]")
        perf = res["perf"]
        if perf["started"]:
            out.append("  " + perf["started"])
        if perf["config"]:
            parts = ["%s=%s" % (k, v) for k, v in perf["config"].items()]
            out.append("  config: " + _short(" ".join(parts), 240))
        out.append("  samples: %d t= lines, vnsched lines: %d" % (
            perf["samples"], perf["vnsched_lines"]))
        procs = perf["processes"]
        if procs:
            ranked = sorted(procs.items(), key=lambda kv: (-kv[1]["max_cpu"], -kv[1]["count"]))
            lim = 25 if full else 10
            out.append("  processes (%d):" % len(procs))
            for name, ent in ranked[:lim]:
                out.append("    %s: %dx, last=%d%%, max=%d%%, t=%s..%ss" % (
                    name, ent["count"], ent["last_cpu"], ent["max_cpu"],
                    ent["first_t"], ent["last_t"]))
            if len(ranked) > lim:
                out.append("    ... %d more processes (--full)" % (len(ranked) - lim))
        if perf["expected"]:
            miss = perf["missing_expected"]
            if miss:
                out.append("  expected process absent from last sample: " + ", ".join(miss))
            else:
                out.append("  expected processes seen in last sample: " +
                           ", ".join(perf["expected"][:8]))
        if perf["peak_thread"]:
            out.append("  busiest thread: %s %d%% of one core" % perf["peak_thread"])
        if perf["frames"]:
            out.append("  last frames: " + perf["frames"])
        if perf["last_samples"]:
            out.append("  last perf samples:")
            for s in perf["last_samples"]:
                out.append("    " + s)
        if perf["x11_metrics"]:
            out.append("  x11 X11Metrics lines: %d" % perf["x11_metrics"])

    if want["errors"]:
        err = res["errors"]
        t = err["totals"]
        out.append("[errors] err=%d warn=%d fixme=%d trace=%d | %d templates" % (
            t["err"], t["warn"], t["fixme"], t["trace"], len(err["templates"])))
        top_n = opts.top
        if full:
            top_n = max(top_n, 30)
        for key, ent in sorted(err["templates"].items(), key=lambda kv: -kv[1][0])[:top_n]:
            count, first_line = ent[0], ent[1]
            out.append("  %dx %s  (line %d)" % (count, _short(ent[3], 190), first_line))
            if full and len(out) < FULL_CAP:
                out.append("      e.g. " + ent[2])
        if err["other_templates"]:
            out.append("  ... %d other templates not stored (cap %d)" % (
                err["other_templates"], MAX_TEMPLATES))

    if want["notable"]:
        groups = res["notable"]["groups"]
        out.append("[notable]")
        if not groups:
            out.append("  (none)")
        per_group = 8 if full else 4
        for gname in GROUP_ORDER:
            g = groups.get(gname)
            if not g:
                continue
            extra = ""
            if g["other"]:
                extra = ", %d more template lines" % g["other"]
            out.append("  %s: %d lines, %d templates%s" % (
                GROUP_LABELS[gname], g["lines"], len(g["templates"]), extra))
            items = sorted(g["templates"].items(), key=lambda kv: -kv[1][0])
            for key, ent in items[:per_group]:
                count, first_l, last_l, example = ent
                out.append("    %dx %s (lines %d..%d) e.g. %s" % (
                    count, _short(_key_text(key), 140), first_l, last_l,
                    _short(example, 110)))
            if len(items) > per_group:
                out.append("    ... %d more templates (--full)" % (len(items) - per_group))

    if want["tail"]:
        out.append("[tail] last %d distinct non-spam lines:" % len(res["tail"]))
        for t in res["tail"]:
            out.append("  " + t)
    return out


def render_summary(results, opts, sections):
    out = []
    out.append("== cross-file summary (%d files) ==" % len(results))
    for r in results:
        ex = r["header"]["exe"].get("engine") or "?"
        trunc = "truncated" if r["truncated"] else "complete"
        out.append("  %s: %.2f MB, %d lines, %s, engine=%s" % (
            r["name"], r["size_mb"], r["lines"], trunc, ex))
    # build identity
    def ident(r):
        vn = r["header"]["vn"]
        parts = []
        for k in ("app", "build", "branch", "commit", "patches"):
            if k in vn:
                parts.append("%s=%s" % (k, vn[k]))
        return " ".join(parts) if parts else "(no [vn] header)"

    ids = [(r["name"], ident(r)) for r in results]
    uniq = {v for _, v in ids}
    if len(uniq) == 1:
        out.append("  build/header: same (%s)" % next(iter(uniq)))
    else:
        out.append("  build/header: differs")
        for name, v in ids:
            out.append("    %s: %s" % (name, _short(v, 180)))
    # patch label / emulator
    for label, getter in (
        ("patches", lambda r: r["header"]["vn"].get("patches") or
            r["header"]["fields"].get("patches_detail") or "?"),
        ("emulator", lambda r: (r["header"]["config"].get("emulator") or
            r["header"]["settings"].get("emulator") or "?")),
        ("presets", lambda r: "box64=%s fex=%s" % (
            r["header"]["config"].get("box64Preset") or r["header"]["settings"].get("box64Preset") or "?",
            r["header"]["config"].get("fexPreset") or r["header"]["settings"].get("fexPreset") or "?")),
    ):
        vals = [(r["name"], getter(r)) for r in results]
        if len({v for _, v in vals}) == 1:
            out.append("  %s: same (%s)" % (label, vals[0][1]))
        else:
            out.append("  %s: differs (%s)" % (
                label, "; ".join("%s=%s" % (n, _short(v, 70)) for n, v in vals)))

    # error templates only in one file
    if "errors" in sections:
        tl = []
        for r in results:
            tl.append({_key_text(k): v[0] for k, v in r["errors"]["templates"].items()})
        shown = 0
        max_show = 12 if opts.full else 6
        for i, r in enumerate(results):
            others = set()
            for j, d in enumerate(tl):
                if j != i:
                    others.update(d.keys())
            mine = [(c, k) for k, c in tl[i].items() if k not in others]
            mine.sort(reverse=True)
            if not mine:
                continue
            for c, k in mine[: (8 if opts.full else 4)]:
                if shown >= max_show:
                    break
                out.append("  only in %s: %dx %s" % (r["name"], c, _short(k, 150)))
                shown += 1
            if shown >= max_show:
                out.append("  ... more single-file error templates omitted")
                break
        if not shown:
            out.append("  error templates: no template appears in just one file")
    return out


# --------------------------------------------------------------------------- main

def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="vnlog.py",
        description="Compact triage digest for huge VNlator game logs (winlator/logs/<game>/).",
        epilog="Sections: %s. Exit codes: 0 at least one file read, 1 no usable input "
               "or all files missing/binary, 2 bad arguments." % ", ".join(SECTIONS),
    )
    parser.add_argument("inputs", nargs="*", metavar="FILE_OR_DIR",
                        help="log file(s) or game log directory(ies); directories are scanned "
                             "recursively for *.txt/*.log sorted by mtime")
    parser.add_argument("--json", action="store_true", help="print structured JSON digest")
    parser.add_argument("--full", action="store_true", help="more lines/templates/processes")
    parser.add_argument("--top", type=int, default=20, metavar="N",
                        help="error template histogram size (default 20)")
    parser.add_argument("--sections", metavar="a,b,c",
                        help="comma-separated subset: " + ",".join(SECTIONS))
    parser.add_argument("--tail", type=int, default=15, metavar="N",
                        help="distinct tail lines (default 15)")
    opts = parser.parse_args(argv)

    if not opts.inputs:
        parser.print_usage(sys.stderr)
        sys.stderr.write("vnlog.py: error: no log file or directory given\n")
        return 1
    if opts.top < 1:
        parser.error("--top must be >= 1")
    if opts.tail < 0:
        parser.error("--tail must be >= 0")
    if opts.sections:
        sections = [s.strip().lower() for s in opts.sections.split(",") if s.strip()]
        bad = [s for s in sections if s not in SECTIONS]
        if bad or not sections:
            parser.error("unknown section(s): %s; valid: %s" % (
                ",".join(bad) or "(empty)", ",".join(SECTIONS)))
    else:
        sections = DEFAULT_SECTIONS

    errors = []
    files = discover(opts.inputs, errors)
    results = []
    for p in files:
        res, err = scan_file(p, sections, opts)
        if err:
            errors.append("%s: %s" % (p, err))
            continue
        results.append(res)

    for e in errors:
        sys.stderr.write("vnlog: %s\n" % e)
    if not results:
        sys.stderr.write("vnlog: no log file could be read\n")
        return 1

    if opts.json:
        out = {
            "files": [],
            "summary": {
                "errors": errors,
                "files": len(results),
            },
        }
        for r in results:
            item = {
                "path": r["path"],
                "name": r["name"],
                "size_bytes": r["size_bytes"],
                "size_mb": r["size_mb"],
                "lines": r["lines"],
                "first_ts": r["first_ts"],
                "last_ts": r["last_ts"],
                "truncated": r["truncated"],
                "truncation_notes": r["truncation_notes"],
                "log_filter": r["log_filter"],
            }
            if "header" in sections:
                h = dict(r["header"])
                h["game_dlls"] = h["game_dlls"]
                item["header"] = h
            if "windows" in sections:
                w = dict(r["windows"])
                w["wine_msgbox"] = [
                    {"text": t, "count": v[0], "first_line": v[1]}
                    for t, v in r["windows"]["wine_msgbox"].items()
                ]
                item["windows"] = w
            if "perf" in sections:
                item["perf"] = r["perf"]
            if "errors" in sections:
                top_n = opts.top if not opts.full else max(opts.top, 30)
                items = sorted(r["errors"]["templates"].items(),
                               key=lambda kv: -kv[1][0])[:top_n]
                item["errors"] = {
                    "totals": r["errors"]["totals"],
                    "template_count": len(r["errors"]["templates"]),
                    "other_templates": r["errors"]["other_templates"],
                    "top": [
                        {"count": ent[0], "first_line": ent[1],
                         "severity": ent[4], "channel": ent[5], "function": ent[6],
                         "template": ent[3], "example": ent[2]}
                        for key, ent in items
                    ],
                }
            if "notable" in sections:
                gl = []
                for gname in GROUP_ORDER:
                    g = r["notable"]["groups"].get(gname)
                    if not g:
                        continue
                    its = sorted(g["templates"].items(), key=lambda kv: -kv[1][0])[: (16 if opts.full else 6)]
                    gl.append({
                        "group": gname, "label": GROUP_LABELS[gname],
                        "lines": g["lines"], "templates": len(g["templates"]),
                        "other": g["other"],
                        "top": [
                            {"key": _key_text(k), "count": e[0], "first_line": e[1],
                             "last_line": e[2], "example": e[3]}
                            for k, e in its
                        ],
                    })
                item["notable"] = {"groups": gl}
            if "tail" in sections:
                item["tail"] = r["tail"]
            out["files"].append(item)
        if len(results) > 1:
            out["summary"]["builds"] = [
                {"name": r["name"], "header": ident_of(r)} for r in results
            ]
            if "errors" in sections:
                uniq = {}
                allsets = [{_key_text(k): v[0] for k, v in r["errors"]["templates"].items()} for r in results]
                for i, r in enumerate(results):
                    others = set()
                    for j, d in enumerate(allsets):
                        if j != i:
                            others.update(d.keys())
                    only = [{"count": c, "template": k} for k, c in sorted(
                        ((k, c) for k, c in allsets[i].items() if k not in others),
                        key=lambda kv: -kv[1])[: (8 if opts.full else 4)]]
                    if only:
                        uniq[r["name"]] = only
                out["summary"]["unique_error_templates"] = uniq
        print(json.dumps(out, indent=2, ensure_ascii=False))
        return 0

    cap = FULL_CAP if opts.full else DEFAULT_CAP
    lines = []
    if len(results) > 1:
        per_file_cap = max(35, (cap - 22) // len(results))
        for r in results:
            block = render_file_text(r, opts, sections)
            if len(block) > per_file_cap:
                extra = len(block) - per_file_cap
                block = block[:per_file_cap] + [
                    "  ... %d more lines (use --full or --sections)" % extra]
            if lines:
                lines.append("")
            lines.extend(block)
        lines.append("")
        lines.extend(render_summary(results, opts, sections))
    else:
        lines = render_file_text(results[0], opts, sections)
    if len(lines) > cap:
        extra = len(lines) - cap
        lines = lines[:cap] + ["... output truncated: %d more lines (use --full or --sections)" % extra]
    sys.stdout.write("\n".join(lines) + "\n")
    return 0


def ident_of(r):
    vn = r["header"]["vn"]
    parts = ["%s=%s" % (k, vn[k]) for k in ("app", "build", "branch", "commit", "patches") if k in vn]
    return " ".join(parts) if parts else "(no [vn] header)"


if __name__ == "__main__":
    sys.exit(main())
