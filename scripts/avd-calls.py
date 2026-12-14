"""Local emulator modem only. No dialer, real device or external call."""
import os, subprocess, time, re, json, statistics, pathlib

assert os.environ['ANDROID_SERIAL'] == 'emulator-5554'
def adb(*args):
    return subprocess.check_output(['adb', *args],timeout=30).decode(errors='replace').strip()
def shell(*args):
    return adb('shell', *args)
assert '1' in [shell('getprop','ro.kernel.qemu'),shell('getprop','ro.boot.qemu')]
pkg = 'com.callguard'
folder = pathlib.Path('measurements')
shell('pm','grant',pkg,'android.permission.READ_CONTACTS')
shell('cmd','role','add-role-holder','android.app.role.CALL_SCREENING',pkg)
time.sleep(2)
adb('logcat','-c')
results = []
for i in range(8):
    number = '+529981234567' if i == 0 else '+120255501%02d' % i
    if i == 4:
        shell('input','keyevent','223')
        time.sleep(2)
    before = adb('logcat','-d','-s','CallGuardScreening:I').count('Call decision:')
    try:
        print('Simulated incoming call',i,adb('emu','gsm','call',number),flush=True)
        for _ in range(20):
            time.sleep(.5)
            log = adb('logcat','-d','-s','CallGuardScreening:I')
            if log.count('Call decision:') > before:
                line = [row for row in log.splitlines() if 'Call decision:' in row][-1]
                print(line,flush=True)
                results.append(dict(index=i,ms=int(re.search(r'\((\d+)ms\)',line)[1]),reason=line.split('Call decision: ')[1]))
                break
    finally:
        subprocess.run(['adb','emu','gsm','cancel',number],timeout=15)
    time.sleep(3)
shell('input','keyevent','224')
shell('input','keyevent','82')
(folder/'calls.json').write_text(json.dumps(results))
assert len(results) == 8, results
assert "Lista negra" in results[0]["reason"]
assert all("Fuera de contactos" in row["reason"] for row in results[1:]), results
assert any(row['index'] >= 4 for row in results)
print('Calls screened:',len(results),'median (ms):',statistics.median(r['ms'] for r in results))
shell('am','start','-W','-n','com.callguard/.MainActivity')
for i in range(30):
    shell('input','keyevent','3')
    shell('am','start','-W','-n','com.callguard/.MainActivity')
    if i in (0,5,11,20,29):
        (folder/f'cycle-{i}.txt').write_text(shell('dumpsys','meminfo',pkg))
    time.sleep(1)
