# PyInstaller: a folder, not one file, because the app starts itself again for every tool it runs.
import pathlib, re, sys
std = set()
for f in pathlib.Path("vendor").glob("*.py"):  # the tools are data to PyInstaller, so name what they import
    std |= {m.split()[0] for m in re.findall(r"^(?:import|from) ([\w.]+)", f.read_text(encoding="utf-8"), re.M)}
a = Analysis(["app.py"], datas=[("ui", "ui"), ("vendor", "vendor"), ("demo", "demo")], hiddenimports=sorted(std),
             excludes=["tkinter", "numpy", "PIL"])
exe = EXE(PYZ(a.pure), a.scripts, [("X utf8", None, "OPTION")], exclude_binaries=True, name="DayTraderDesk", console=False, icon="icon.ico", upx=False)
COLLECT(exe, a.binaries, a.datas, name="DayTraderDesk", upx=False)
