"""Test files for the device test: a folder for the file manager, a zip with cp932 (Shift-JIS) names
and no UTF-8 flag, as Japanese Windows tools write them."""
import os
import shutil
import zipfile

JP_DIR = "テストゲーム"
JP_TEXT = "説明書.txt"


class _Cp932Info(zipfile.ZipInfo):
    def _encodeFilenameFlags(self):
        return self.filename.encode("cp932"), self.flag_bits & ~0x800


def japanese_zip(path, exe):
    with zipfile.ZipFile(path, "w") as z:
        for name, data in ((f"{JP_DIR}/{JP_TEXT}", "読んでください\r\n".encode("cp932")),
                           (f"{JP_DIR}/ゲーム.exe", exe)):
            info = _Cp932Info(name, date_time=(2020, 1, 2, 3, 4, 6))
            z.writestr(info, data)


def build(local, programs):
    """Creates the folder tree that is pushed to Download/VNTest. `programs` holds the vntest exes."""
    shutil.rmtree(local, ignore_errors=True)
    for name in ("vntest32.exe", "vntest64.exe", "vntestd3d.exe"):
        folder = os.path.join(local, name[:-4])
        os.makedirs(folder)
        shutil.copy(os.path.join(programs, name), folder)
        with open(os.path.join(folder, "data.txt"), "w") as f:
            f.write("data\n")
    work = os.path.join(local, "work")
    os.makedirs(os.path.join(work, "src", "inner"))
    os.makedirs(os.path.join(work, "dst"))
    for name, data in (("copy_me.txt", "copy"), ("move_me.txt", "move"), ("rename_me.txt", "rename"),
                       ("delete_me.txt", "delete"), ("replace_me.txt", "new content")):
        with open(os.path.join(work, "src", name), "w") as f:
            f.write(data)
    with open(os.path.join(work, "src", "inner", "deep.txt"), "w") as f:
        f.write("deep")
    with open(os.path.join(work, "dst", "replace_me.txt"), "w") as f:
        f.write("old content")
    with open(os.path.join(programs, "vntest32.exe"), "rb") as f:
        japanese_zip(os.path.join(work, "src", "nihongo.zip"), f.read())
