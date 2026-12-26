/* IGraphBuilder::Render() of a pin that offers 32-bit float PCM only must end in an audio renderer.
 * CatSystem2's WebM Vorbis decoder is such a pin; when Render() fails the engine drops the movie.
 * Build: i686-w64-mingw32-gcc -O1 float-audio-render.c -o float-audio-render.exe -lole32 -luuid -lstrmiids
 * Exit code 0 = rendered. */
#define COBJMACROS
#include <dshow.h>
#include <stdio.h>

static WAVEFORMATEX format = {3 /* WAVE_FORMAT_IEEE_FLOAT */, 2, 48000, 48000 * 8, 8, 32, 0};
static IFilterGraph *graph;
static IPin *peer;
static IBaseFilter source_filter;
static IPin source_pin;

static void fill_type(AM_MEDIA_TYPE *mt)
{
    memset(mt, 0, sizeof(*mt));
    mt->majortype = MEDIATYPE_Audio;
    mt->subtype = MEDIASUBTYPE_IEEE_FLOAT;
    mt->formattype = FORMAT_WaveFormatEx;
    mt->bFixedSizeSamples = TRUE;
    mt->lSampleSize = format.nBlockAlign;
    mt->cbFormat = sizeof(format);
    mt->pbFormat = CoTaskMemAlloc(sizeof(format));
    memcpy(mt->pbFormat, &format, sizeof(format));
}

/* IEnumMediaTypes with the single type above. */
static int enum_pos;
static HRESULT WINAPI types_qi(IEnumMediaTypes *iface, REFIID iid, void **out) { *out = iface; return S_OK; }
static ULONG WINAPI types_ref(IEnumMediaTypes *iface) { return 2; }
static HRESULT WINAPI types_next(IEnumMediaTypes *iface, ULONG count, AM_MEDIA_TYPE **mts, ULONG *ret)
{
    ULONG n = 0;
    if (count && !enum_pos)
    {
        mts[0] = CoTaskMemAlloc(sizeof(**mts));
        fill_type(mts[0]);
        enum_pos = n = 1;
    }
    if (ret) *ret = n;
    return n == count ? S_OK : S_FALSE;
}
static HRESULT WINAPI types_skip(IEnumMediaTypes *iface, ULONG count) { enum_pos += count; return S_OK; }
static HRESULT WINAPI types_reset(IEnumMediaTypes *iface) { enum_pos = 0; return S_OK; }
static HRESULT WINAPI types_clone(IEnumMediaTypes *iface, IEnumMediaTypes **out) { return E_NOTIMPL; }
static IEnumMediaTypesVtbl types_vtbl = {types_qi, types_ref, types_ref, types_next, types_skip, types_reset, types_clone};
static IEnumMediaTypes types_enum = {&types_vtbl};

/* IEnumPins with the single output pin. */
static int pin_pos;
static HRESULT WINAPI pins_qi(IEnumPins *iface, REFIID iid, void **out) { *out = iface; return S_OK; }
static ULONG WINAPI pins_ref(IEnumPins *iface) { return 2; }
static HRESULT WINAPI pins_next(IEnumPins *iface, ULONG count, IPin **pins, ULONG *ret)
{
    ULONG n = 0;
    if (count && !pin_pos) { pins[0] = &source_pin; pin_pos = n = 1; }
    if (ret) *ret = n;
    return n == count ? S_OK : S_FALSE;
}
static HRESULT WINAPI pins_skip(IEnumPins *iface, ULONG count) { pin_pos += count; return S_OK; }
static HRESULT WINAPI pins_reset(IEnumPins *iface) { pin_pos = 0; return S_OK; }
static HRESULT WINAPI pins_clone(IEnumPins *iface, IEnumPins **out) { return E_NOTIMPL; }
static IEnumPinsVtbl pins_vtbl = {pins_qi, pins_ref, pins_ref, pins_next, pins_skip, pins_reset, pins_clone};
static IEnumPins pins_enum = {&pins_vtbl};

static HRESULT WINAPI pin_qi(IPin *iface, REFIID iid, void **out)
{
    if (IsEqualGUID(iid, &IID_IUnknown) || IsEqualGUID(iid, &IID_IPin)) { *out = iface; return S_OK; }
    *out = NULL;
    return E_NOINTERFACE;
}
static ULONG WINAPI pin_ref(IPin *iface) { return 2; }
static HRESULT WINAPI pin_connect(IPin *iface, IPin *other, const AM_MEDIA_TYPE *wanted)
{
    AM_MEDIA_TYPE mt;
    HRESULT hr;

    if (peer) return VFW_E_ALREADY_CONNECTED;
    fill_type(&mt);
    if ((hr = IPin_ReceiveConnection(other, iface, &mt)) == S_OK)
    {
        peer = other;
        IPin_AddRef(peer);
    }
    CoTaskMemFree(mt.pbFormat);
    return hr;
}
static HRESULT WINAPI pin_receive(IPin *iface, IPin *other, const AM_MEDIA_TYPE *mt) { return E_UNEXPECTED; }
static HRESULT WINAPI pin_disconnect(IPin *iface)
{
    if (!peer) return S_FALSE;
    IPin_Release(peer);
    peer = NULL;
    return S_OK;
}
static HRESULT WINAPI pin_connected_to(IPin *iface, IPin **out)
{
    if ((*out = peer)) IPin_AddRef(peer);
    return peer ? S_OK : VFW_E_NOT_CONNECTED;
}
static HRESULT WINAPI pin_connection_type(IPin *iface, AM_MEDIA_TYPE *mt)
{
    if (!peer) return VFW_E_NOT_CONNECTED;
    fill_type(mt);
    return S_OK;
}
static HRESULT WINAPI pin_info(IPin *iface, PIN_INFO *info)
{
    info->pFilter = &source_filter;
    info->dir = PINDIR_OUTPUT;
    memcpy(info->achName, L"out", sizeof(L"out"));
    return S_OK;
}
static HRESULT WINAPI pin_direction(IPin *iface, PIN_DIRECTION *dir) { *dir = PINDIR_OUTPUT; return S_OK; }
static HRESULT WINAPI pin_id(IPin *iface, WCHAR **id)
{
    *id = CoTaskMemAlloc(8);
    memcpy(*id, L"out", sizeof(L"out"));
    return S_OK;
}
static HRESULT WINAPI pin_accept(IPin *iface, const AM_MEDIA_TYPE *mt) { return S_OK; }
static HRESULT WINAPI pin_types(IPin *iface, IEnumMediaTypes **out) { enum_pos = 0; *out = &types_enum; return S_OK; }
static HRESULT WINAPI pin_internal(IPin *iface, IPin **pins, ULONG *count) { return E_NOTIMPL; }
static HRESULT WINAPI pin_ok(IPin *iface) { return S_OK; }
static HRESULT WINAPI pin_segment(IPin *iface, REFERENCE_TIME start, REFERENCE_TIME stop, double rate) { return S_OK; }
static IPinVtbl pin_vtbl = {pin_qi, pin_ref, pin_ref, pin_connect, pin_receive, pin_disconnect,
        pin_connected_to, pin_connection_type, pin_info, pin_direction, pin_id, pin_accept, pin_types,
        pin_internal, pin_ok, pin_ok, pin_ok, pin_segment};
static IPin source_pin = {&pin_vtbl};

static HRESULT WINAPI filter_qi(IBaseFilter *iface, REFIID iid, void **out)
{
    if (IsEqualGUID(iid, &IID_IUnknown) || IsEqualGUID(iid, &IID_IPersist)
            || IsEqualGUID(iid, &IID_IMediaFilter) || IsEqualGUID(iid, &IID_IBaseFilter))
    {
        *out = iface;
        return S_OK;
    }
    *out = NULL;
    return E_NOINTERFACE;
}
static ULONG WINAPI filter_ref(IBaseFilter *iface) { return 2; }
static HRESULT WINAPI filter_class(IBaseFilter *iface, CLSID *id) { *id = GUID_NULL; return S_OK; }
static HRESULT WINAPI filter_ok(IBaseFilter *iface) { return S_OK; }
static HRESULT WINAPI filter_run(IBaseFilter *iface, REFERENCE_TIME start) { return S_OK; }
static HRESULT WINAPI filter_state(IBaseFilter *iface, DWORD timeout, FILTER_STATE *state)
{
    *state = State_Stopped;
    return S_OK;
}
static HRESULT WINAPI filter_set_clock(IBaseFilter *iface, IReferenceClock *clock) { return S_OK; }
static HRESULT WINAPI filter_get_clock(IBaseFilter *iface, IReferenceClock **clock) { *clock = NULL; return S_OK; }
static HRESULT WINAPI filter_pins(IBaseFilter *iface, IEnumPins **out) { pin_pos = 0; *out = &pins_enum; return S_OK; }
static HRESULT WINAPI filter_find(IBaseFilter *iface, LPCWSTR id, IPin **pin) { *pin = &source_pin; return S_OK; }
static HRESULT WINAPI filter_info(IBaseFilter *iface, FILTER_INFO *info)
{
    memcpy(info->achName, L"float source", sizeof(L"float source"));
    if ((info->pGraph = graph)) IFilterGraph_AddRef(graph);
    return S_OK;
}
static HRESULT WINAPI filter_join(IBaseFilter *iface, IFilterGraph *g, LPCWSTR name) { graph = g; return S_OK; }
static HRESULT WINAPI filter_vendor(IBaseFilter *iface, LPWSTR *info) { return E_NOTIMPL; }
static IBaseFilterVtbl filter_vtbl = {filter_qi, filter_ref, filter_ref, filter_class, filter_ok, filter_ok,
        filter_run, filter_state, filter_set_clock, filter_get_clock, filter_pins, filter_find, filter_info,
        filter_join, filter_vendor};
static IBaseFilter source_filter = {&filter_vtbl};

int main(void)
{
    IGraphBuilder *builder;
    IEnumFilters *filters;
    IBaseFilter *filter;
    HRESULT hr;

    CoInitialize(NULL);
    CoCreateInstance(&CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, &IID_IGraphBuilder, (void **)&builder);
    IGraphBuilder_AddFilter(builder, &source_filter, L"float source");
    hr = IGraphBuilder_Render(builder, &source_pin);
    printf("Render float pin hr %#lx\n", hr);
    IGraphBuilder_EnumFilters(builder, &filters);
    while (IEnumFilters_Next(filters, 1, &filter, NULL) == S_OK)
    {
        FILTER_INFO info;
        IBaseFilter_QueryFilterInfo(filter, &info);
        printf("filter: %ls\n", info.achName);
        IFilterGraph_Release(info.pGraph);
        IBaseFilter_Release(filter);
    }
    fflush(stdout);
    return FAILED(hr);
}
