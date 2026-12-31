"""Hangs a QR code in the room that the emulator's camera looks at."""
import os, pathlib, segno, sys

if "scan" not in os.environ.get("BROWSER", ""): sys.exit()

room = pathlib.Path(os.environ["ANDROID_HOME"]) / "emulator/resources"
segno.make("HTTP://LOCALHOST:8127/HUNG").save(str(room / "code.png"), scale=12, border=4)
posters = room / "Toren1BD.posters"
print(posters.read_text() if posters.exists() else "no posters file")
with posters.open("a") as file: file.write("\nposter code\nsize 1 1\nposition 0 0 -1.6\nrotation 0 0 0\ndefault code.png\n")
