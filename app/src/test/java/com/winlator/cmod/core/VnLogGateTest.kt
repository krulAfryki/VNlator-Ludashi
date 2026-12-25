package com.winlator.cmod.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** [VnLogFilter.drop] stops lines before the log callbacks: what is written, counted and detected must stay the same. */
class VnLogGateTest {
    private val wine = listOf(
        "trace:quartz:filter_inner_Release 0034AB%d decreasing refcount to 2.",
        "trace:quartz:wg_parser_get_next_read_offset Returning %d",
        "warn:d3d:wined3d_output_get_raster_status Failed to get raster status, hr 0x8876086a.",
        "trace:reg:NtOpenKeyEx (0x%d,L\"Software\\\\Wine\",20019,0021F0%d)",
        "trace:reg:NtQueryValueKey (0x40,L\"value %d\",2,0021F000,%d)",
        "trace:seh:RtlUnwindEx x16=00000000%d x17=0000007ffd2000 x18=000000000021f000",
        "trace:seh:dispatch_exception code=c0000005 (EXCEPTION_ACCESS_VIOLATION) flags=0 addr=000000000040%d",
        "trace:seh:dispatch_exception code=406d1388 (EXCEPTION_WINE_NAME_THREAD) flags=0 addr=0000007FF%d",
        "trace:seh:dispatch_exception  rax=00000000%d",
        "trace:x11drv:client_surface_update_offscreen %d offscreen 1",
        "trace:x11drv:X11DRV_WindowPosChanged win 0x10056/400007 new_rects { window (%d,10)-(650,490), client (14,40)-(646,486) } style 14cf0000 flags 00000043",
        "fixme:d3d:swapchain_gl_present Unhandled present options %d.",
        "warn:module:load_dll Failed to load module L\"plugin%d.dll\"; status=c0000135",
        "warn:module:map_view noexec filesystem? %d",
        "trace:module:map_image_into_view mapping section %d",
        "err:module:import_dll Library mfc140u.dll (which is needed by L\"D:\\\\game\\\\a%d.exe\") not found",
        "err:ddraw:ddraw_surface_blt failed %d",
        "warn:file:NtCreateFile L\"\\\\??\\\\D:\\\\game\\\\save%d.dat\" not found (c0000034)",
        "warn:file:CreateFileW Unable to create file L\"D:\\\\game\\\\x%d\" (status c0000034)",
        "trace:file:NtCreateFile opened handle %d",
        "err:ole:com_get_class_object class {12345678-1234-1234-0102-03040506070%d} not registered",
        "warn:combase:CoCreateInstance class {12345678-1234-1234-0102-030405060708} not registered %d",
        "warn:debugstr:OutputDebugStringA \"script line %d\\n\"",
        "trace:loaddll:build_module Loaded L\"D:\\\\game\\\\game.exe\" at 00400000: native %d",
        "trace:msgbox:MSGBOX_OnInit L\"Cannot open data %d\"",
        "trace:dialog:DIALOG_CreateIndirect CAPTION L\"Title %d\"",
        "trace:dialog:EndDialog 00010%d 1",
        "trace:quartz:FilterGraph2_RenderFile (0021F000/0021F004)->(L\"D:\\\\game\\\\op.mpg\", (null)) %d",
        "trace:quartz:MediaControl_Run graph 0034AB00. %d",
        "trace:quartz:vmr_render renderer %d",
        "trace:quartz:MediaEventSink_Notify graph 0034AB00, code 0x1, param %d.",
        "trace:quartz:MediaSeeking_SetPositions graph 0034AB00, current %d.",
        "trace:quartz:MediaSeekingPassThru_GetStopPosition iface %d",
        "warn:quartz:parser_sink_connect Unsupported type %d",
        "trace:mci:mciSendStringW (L\"play movie %d\")",
        "trace:wmvcore:reader_Start reader 0034AB00, start %d",
        "trace:mfplat:MFCreateSourceReaderFromURL %d",
        "trace:mf:mfsession_Start %d",
        "trace:mfplat:async_result_Release %d",
        "warn:font:new_ft_face Failed to open face %d",
        "trace:font:x vnfont: missing L\"Font%d\"",
        "trace:loader:x Wine Mono is not installed %d",
        "trace:seh:x virtual_setup_exception stack overflow %d",
        "trace:thread:setjmp %d",
        "warn:winediag:x VK_ERROR_DEVICE_LOST %d",
        "trace:wg:src_getrange_cb offset %d",
        "trace:environ:ExpandEnvironmentStringsW %d",
        "fixme:ntdll:NtQuerySystemInformation info_class %d",
        "err:sync:RtlpWaitForCriticalSection section 00D2AAA%d wait timed out",
    )
    private val other = listOf("[vnperf] x11 X11Metrics seconds=2.00 present=%d submit=1", "[start] engine %d",
        "[BOX64] Using default(1) mode %d", "vnscreen: mode 800x600 desktop 1280x720", "vnfont: missing L\"Plain%d\"",
        "wine: Unhandled page fault on read access to 00000000 at address 0040%d, starting debugger...",
        "0:00:00.1 1 0x7 INFO GST_ELEMENT_FACTORY gst.c:1:f: creating element \"avdec_mpeg2video\" %d",
        "Wine Gecko? Could not find Wine Gecko %d", "plain output noexec %d", "")

    /** Mostly floods of the same few messages, some rare ones, some with their own text each time. */
    private fun log(seed: Int, count: Int): List<String> {
        val random = Random(seed)
        return List(count) { i ->
            val number = if (random.nextBoolean()) random.nextInt(10) else random.nextInt(100_000)
            when (random.nextInt(20)) {
                0 -> other[random.nextInt(other.size)].replace("%d", "$number")
                1 -> "trace:reg:NtCreateKey (0x38,L\"Key$i\",0021F000)"
                else -> "761.${100 + i % 900}:0020:0024:" + wine[random.nextInt(wine.size)].replace("%d", "$number")
            }
        }
    }

    private class Result(val written: List<String>, val passed: List<String>, val dropped: List<String>,
                         val suppressed: Long, val top: Map<String, Int>, val summary: List<String>)

    @Test fun writesAndSumsUpLikeTheOldFilter() {
        for (seed in 0 until 4) {
            val lines = log(seed, if (seed == 0) 200_000 else 30_000)
            var clock = 0L
            val old = OldVnLogFilter { clock }
            val oldSummary = VnLogSummary { clock }
            val oldWritten = ArrayList<String>()
            for (line in lines) {
                clock += seed.toLong() // budgets stand still or refill
                oldSummary.observe(line)?.let(oldWritten::add)
                if (old.accept(line)) oldWritten.add(line)
            }
            val end = clock

            clock = 0
            val filter = VnLogFilter { clock }
            val summary = VnLogSummary { clock }
            val written = ArrayList<String>()
            var dropped = 0
            for (line in lines) {
                clock += seed.toLong()
                if (filter.drop(line)) { dropped++; consumersDoNotNeed(line); continue }
                summary.observe(line)?.let(written::add)
                if (filter.accept(line)) written.add(line)
            }
            assertEquals(end, clock)
            assertEquals(oldWritten, written)
            assertEquals(old.written, filter.written)
            assertEquals(old.suppressed, filter.suppressed)
            // Lines without a header were listed as "null" before when they named a problem.
            fun top(pairs: List<Pair<String, Int>>) = pairs.associate { it.first.removePrefix("null").trim() to it.second }
            assertEquals(top(old.top(100_000)), top(filter.top(100_000)))
            assertEquals(oldSummary.render("end", null), summary.render("end", null))
            assertTrue("seed $seed: $dropped of ${lines.size}", dropped > lines.size / 5)
        }
    }

    private fun consumersDoNotNeed(line: String) {
        assertNull(line, CrashWatch.kindOf(line))
        assertNull(line, ScreenAdvisor.parse(line))
        assertNull(line, MissingRuntime.match(line))
        for (part in listOf("trace:msgbox:", "trace:dialog:", "trace:loaddll:", ":err:", "wine: ", "vnfont:", "vnscreen:"))
            assertFalse(line, line.contains(part))
    }

    /** What the test suite's listener reads about movies, also when the log has long stopped writing it. */
    @Test fun movieLinesAlwaysReachTheListeners() {
        val filter = VnLogFilter { 0 }
        val movie = listOf("trace:quartz:FilterGraph2_RenderFile (0021F000)->(L\"D:\\\\g\\\\op.mpg\", (null))",
            "trace:quartz:FilterGraph2_RenderFile Returning 0x80040216.", "trace:quartz:FilterGraph2_AddSourceFilter graph 0034AB00.",
            "trace:quartz:MediaControl_Run graph 0034AB00.", "trace:quartz:MediaFilter_Stop graph 0034AB00.",
            "trace:quartz:MediaControl_Pause graph 0034AB00.", "trace:quartz:vmr_render renderer 0034AB00.",
            "trace:quartz:video_renderer_render renderer 0034AB00.", "trace:quartz:MediaEventSink_Notify graph 0034AB00, code 0x1, param 0.",
            "trace:quartz:MediaSeeking_SetPositions graph 0034AB00.", "trace:mci:mciSendStringW (L\"open op.avi alias a\")",
            "trace:mci:mciSendStringA (\"x\")", "trace:wmvcore:WMReader_Open reader 0034AB00, url L\"a.wmv\".",
            "trace:wmvcore:reader_Start reader 0034AB00.", "trace:wmvcore:reader_Close reader 0034AB00.",
            "trace:mfplat:MFCreateSourceReaderFromURL L\"a.mp4\"", "trace:mf:mfsession_Start session 0034AB00.",
            "trace:mf:mfsession_Stop session 0034AB00.", "trace:mfplay:media_player_CreateMediaItemFromURL L\"a.mp4\"")
        for (line in movie) repeat(100) { assertFalse(line, filter.drop("0020:0024:$line")) }
        for (noise in listOf("trace:quartz:filter_inner_AddRef 0034AB00 increasing refcount to 3.",
            "trace:quartz:filter_inner_Release 0034AB00 decreasing refcount to 2.", "trace:quartz:pin_QueryInterface pin 0034AB00",
            "trace:quartz:SourceSeekingImpl_GetStopPosition iface 0034AB00.", "trace:reg:NtOpenKeyEx (0x38,L\"CLSID\")",
            "trace:seh:RtlUnwindEx x16=0000000000000000"))
            assertTrue(noise, (1..100).count { filter.drop("0020:0024:$noise") } >= 90)
    }

    @Test fun parsesLikeTheOldPattern() {
        val pattern = Regex("""^(?:(\d+\.\d+):)?(?:([0-9a-f]{4}):[0-9a-f]{4}:)?(err|warn|fixme|trace):([a-z0-9_]+):([A-Za-z0-9_]+) ?""")
        val samples = log(9, 5000) + listOf("err:", "err:a:", "err:a:b", "err:a:b ", "1.:err:a:b", "1.2:err:a:b c", "1.2:0020:err:a:b",
            "0020:0024:trace:A:b", "002g:0024:trace:a:b", "0020:0024:trace:a: b", "12:0020:0024:warn:a_1:B_2  two", "fixme:a:b\tc")
        for (line in samples) {
            val m = pattern.find(line)
            val p = VnLogText.parse(line)
            if (m == null) assertNull(line, p.level) else {
                assertEquals(line, m.groupValues[1].toDoubleOrNull(), p.time)
                assertEquals(line, m.groupValues[2].ifEmpty { null }, p.pid)
                assertEquals(line, m.groupValues.drop(3), listOf(p.level, p.channel, p.function))
                assertEquals(line, line.substring(m.range.last + 1), p.message)
            }
        }
    }
}
