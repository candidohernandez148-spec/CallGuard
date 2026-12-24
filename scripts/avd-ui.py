"""Smoke test using a synthetic number on a new CI emulator only."""
import subprocess, re, time, sys
import xml.etree.ElementTree as ET

phase = sys.argv[1]
def adb(*args):
    return subprocess.check_output(["adb", "shell", *args], timeout=25)

def tap_node(node):
    x, y, r, b = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("input", "tap", str((x+r)//2), str((y+b)//2))

def find(label, tap=False):
    waited = False
    for _ in range(8):
        time.sleep(1)
        # A failed dump can leave the previous screen on disk, even with exit code 0.
        path = "/sdcard/guard.xml"
        adb("rm", "-f", path)
        adb("uiautomator", "dump", path)
        xml = adb(f"if test -s {path}; then cat {path}; fi")
        if not xml.strip():
            continue
        root = ET.fromstring(xml)
        with open("measurements/" + phase + ".xml", "wb") as f:
            f.write(xml)
        wait = root.find(".//node[@resource-id='android:id/aerr_wait']")
        if wait is not None:
            title = root.find(".//node[@resource-id='android:id/alertTitle']")
            message = title.get("text", "") if title is not None else ""
            if phase != "reboot" or waited or message != "System UI isn't responding":
                raise AssertionError("Android ANR: " + message)
            with open("measurements/reboot-system-ui.xml", "wb") as f:
                f.write(xml)
            print("Waiting once for Android System UI after reboot", flush=True)
            tap_node(wait)
            waited = True
            time.sleep(3)
            continue
        for node in root.iter("node"):
            attrs = node.attrib
            if attrs.get("package") != "com.callguard":
                continue
            if label in [attrs.get("text"), attrs.get("content-desc"), attrs.get("class")]:
                if tap:
                    tap_node(node)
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
