"""Smoke test using a synthetic number on a new CI emulator only."""
import subprocess, re, time, sys
import xml.etree.ElementTree as ET

phase = sys.argv[1]
def adb(*args):
    return subprocess.check_output(["adb", "shell", *args], timeout=25)

def find(label, tap=False):
    for _ in range(4):
        time.sleep(1)
        adb("uiautomator", "dump", "/sdcard/guard.xml")
        xml = adb("cat", "/sdcard/guard.xml")
        with open("measurements/" + phase + ".xml", "wb") as f:
            f.write(xml)
        for node in ET.fromstring(xml).iter("node"):
            attrs = node.attrib
            if label in [attrs.get("text"), attrs.get("content-desc"), attrs.get("class")]:
                if tap:
                    x,y,r,b = map(int, re.findall(r"\d+",attrs["bounds"]))
                    adb("input","tap",str((x+r)//2),str((y+b)//2))
                return
    raise AssertionError(label)

def screenshot(name):
    if phase == "final":
        time.sleep(1)
        with open("measurements/" + name + ".png","wb") as f:
            subprocess.run(["adb","exec-out","screencap","-p"],stdout=f,check=True)

screenshot("protection")
find("Reglas", True)
find("Lista negra")
if phase == "first":
    find("android.widget.EditText", True)
    adb("input","text","+529981234567")
    time.sleep(1)
    if b"mInputShown=true" in adb("dumpsys","input_method"):
        adb("input","keyevent","4")
    find("Añadir", True)
find("Ver lista (1)", True)
find("Quitar")
screenshot("rules")
find("Actividad", True)
find("Historial de llamadas")
screenshot("activity")
