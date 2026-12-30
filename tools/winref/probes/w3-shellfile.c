#define COBJMACROS
#include "w2.h"
#include <shlobj.h>
#include <shellapi.h>
/* Installers: shortcuts (IShellLink) and SHFileOperation return codes. */
static void touch(const char *p) { CloseHandle(CreateFileA(p, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL)); }
static int ex(const char *p) { return GetFileAttributesA(p) != INVALID_FILE_ATTRIBUTES; }
static void op(const char *label, UINT func, const char *from, const char *to, FILEOP_FLAGS fl)
{
    SHFILEOPSTRUCTA s = {0}; char f[600] = {0}, t[600] = {0}, cwd[MAX_PATH]; const char *p; int n = 0, r;
    GetCurrentDirectoryA(MAX_PATH, cwd);
    for (p = from; *p; p += strlen(p) + 1) n += sprintf(f + n, "%s\\%s", cwd, p) + 1;
    if (to) { n = 0; for (p = to; *p; p += strlen(p) + 1) n += sprintf(t + n, "%s\\%s", cwd, p) + 1; }
    s.wFunc = func; s.pFrom = f; s.pTo = to ? t : NULL; s.fFlags = fl | FOF_NOCONFIRMATION | FOF_NOERRORUI | FOF_SILENT | FOF_NOCONFIRMMKDIR;
    r = SHFileOperationA(&s);
    P("%s: ret=%x aborted=%d", label, r, s.fAnyOperationsAborted != 0);
}
int main(void)
{
    IShellLinkA *l; IPersistFile *pf; HRESULT hr; char buf[MAX_PATH], cwd[MAX_PATH]; WCHAR w[MAX_PATH]; int idx; WORD hk; WIN32_FIND_DATAA fd;
    GetCurrentDirectoryA(MAX_PATH, cwd);
    CreateDirectoryA("w3so", NULL); CreateDirectoryA("w3so\\src", NULL); CreateDirectoryA("w3so\\src\\sub", NULL); touch("w3so\\src\\a.dat"); touch("w3so\\src\\sub\\b.dat");
    op("copy folder", FO_COPY, "w3so\\src\0", "w3so\\dst\0", 0); P(" dst a=%d src sub=%d dst/src=%d", ex("w3so\\dst\\a.dat"), ex("w3so\\dst\\sub\\b.dat"), ex("w3so\\dst\\src"));
    op("copy folder again", FO_COPY, "w3so\\src\0", "w3so\\dst\0", 0); P(" dst/src/a=%d", ex("w3so\\dst\\src\\a.dat"));
    op("copy wildcard new dir", FO_COPY, "w3so\\src\\*.*\0", "w3so\\dst2\0", 0); P(" a=%d b=%d", ex("w3so\\dst2\\a.dat"), ex("w3so\\dst2\\sub\\b.dat"));
    op("copy missing", FO_COPY, "w3so\\none.dat\0", "w3so\\x\0", 0);
    op("copy onto itself", FO_COPY, "w3so\\src\\a.dat\0", "w3so\\src\\a.dat\0", 0);
    op("move file to new dir", FO_MOVE, "w3so\\dst2\\a.dat\0", "w3so\\new\\a.dat\0", 0); P(" there=%d gone=%d", ex("w3so\\new\\a.dat"), !ex("w3so\\dst2\\a.dat"));
    op("rename", FO_RENAME, "w3so\\new\\a.dat\0", "w3so\\new\\c.dat\0", 0); P(" there=%d", ex("w3so\\new\\c.dat"));
    op("two files multi", FO_COPY, "w3so\\src\\a.dat\0w3so\\new\\c.dat\0", "w3so\\m1\0w3so\\m2\0", FOF_MULTIDESTFILES); P(" m1=%d m2=%d", ex("w3so\\m1"), ex("w3so\\m2"));
    op("delete wildcard", FO_DELETE, "w3so\\src\\*\0", NULL, 0); P(" a=%d sub=%d dir=%d", ex("w3so\\src\\a.dat"), ex("w3so\\src\\sub"), ex("w3so\\src"));
    op("delete missing", FO_DELETE, "w3so\\none\0", NULL, 0);
    op("delete tree", FO_DELETE, "w3so\0", NULL, 0); P(" left=%d", ex("w3so"));
    CoInitialize(NULL);
    hr = CoCreateInstance(&CLSID_ShellLink, NULL, CLSCTX_INPROC_SERVER, &IID_IShellLinkA, (void **)&l); P("link create=%08lx", hr); if (FAILED(hr)) return 0;
    GetModuleFileNameA(NULL, buf, MAX_PATH);
    IShellLinkA_SetPath(l, buf); IShellLinkA_SetArguments(l, "-w \"a b\""); IShellLinkA_SetWorkingDirectory(l, cwd); IShellLinkA_SetDescription(l, "desc"); IShellLinkA_SetIconLocation(l, buf, 2); IShellLinkA_SetShowCmd(l, SW_SHOWMAXIMIZED); IShellLinkA_SetHotkey(l, 0x0341);
    IShellLinkA_QueryInterface(l, &IID_IPersistFile, (void **)&pf);
    swprintf(w, MAX_PATH, L"%hs\\w3 link.lnk", cwd);
    hr = IPersistFile_Save(pf, w, TRUE); P("save=%08lx exists=%d", hr, ex("w3 link.lnk"));
    IPersistFile_Release(pf); IShellLinkA_Release(l);
    CoCreateInstance(&CLSID_ShellLink, NULL, CLSCTX_INPROC_SERVER, &IID_IShellLinkA, (void **)&l); IShellLinkA_QueryInterface(l, &IID_IPersistFile, (void **)&pf);
    P("load=%08lx", IPersistFile_Load(pf, w, STGM_READ));
    buf[0] = 0; hr = IShellLinkA_GetPath(l, buf, MAX_PATH, &fd, 0); P("path=%08lx name=%s size>0=%d", hr, strrchr(buf, '\\') ? strrchr(buf, '\\') + 1 : buf, fd.nFileSizeLow > 0);
    IShellLinkA_GetArguments(l, buf, MAX_PATH); P("args=%s", buf);
    IShellLinkA_GetWorkingDirectory(l, buf, MAX_PATH); P("workdir same=%d", !lstrcmpiA(buf, cwd));
    IShellLinkA_GetDescription(l, buf, MAX_PATH); P("desc=%s", buf);
    IShellLinkA_GetIconLocation(l, buf, MAX_PATH, &idx); P("icon idx=%d", idx);
    IShellLinkA_GetShowCmd(l, &idx); IShellLinkA_GetHotkey(l, &hk); P("show=%d hotkey=%x", idx, hk);
    P("resolve=%08lx", IShellLinkA_Resolve(l, NULL, SLR_NO_UI));
    DeleteFileA("w3 link.lnk");
    P("empty path get=%08lx", (IShellLinkA_SetPath(l, ""), IShellLinkA_GetPath(l, buf, MAX_PATH, NULL, 0)));
    return 0;
}
