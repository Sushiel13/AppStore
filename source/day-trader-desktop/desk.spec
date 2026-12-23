# PyInstaller: a folder, not one file, so that the app opens quickly.
a = Analysis(["app.py"], datas=[("ui", "ui"), ("data", "data")], excludes=["tkinter", "numpy", "PIL"])
exe = EXE(PYZ(a.pure), a.scripts, [("X utf8", None, "OPTION")], exclude_binaries=True, name="DayTraderDesk", console=False, icon="icon.ico", upx=False)
COLLECT(exe, a.binaries, a.datas, name="DayTraderDesk", upx=False)
