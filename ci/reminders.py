"""Reminder tests that need a real Android system. Run by ci/reminders.sh, with an emulator already running."""
import datetime as dt, json, os, re, subprocess, sys, time, traceback

ADB, OUT = os.environ["ADB"], os.environ["OUT"]
APP, APK = "app.braindump", "app/build/outputs/apk/debug/app-debug.apk"
DATA = "files/brain-dump.json"
ON_TIME = 15  # seconds


def adb(*args, check=True, **more):
    done = subprocess.run([ADB, *args], capture_output=True, text=True, timeout=300, **more)
    assert not check or done.returncode == 0, f"adb {' '.join(args)} failed: {done.stdout[-500:]} {done.stderr[-500:]}"
    return done.stdout

def sh(command, check=True, **more):
    return adb("shell", command, check=check, **more)

def device_now():
    return dt.datetime.strptime(sh("date '+%Y-%m-%d %H:%M:%S'").strip(), "%Y-%m-%d %H:%M:%S")

def in_minutes(minutes):
    """A whole minute at least [minutes] away."""
    return (device_now() + dt.timedelta(minutes=minutes, seconds=59)).replace(second=0)

def screenshot(name):
    with open(f"{OUT}/{name}.png", "wb") as file:
        file.write(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)

def sent():
    """Every reminder sent, as (due, at)."""
    found = re.findall(r"Sent a (?:reminder|stand-in for one) that was due at (\S+), at (\S+)", adb("logcat", "-d", "-s", "Reminders:I"))
    return [tuple(dt.datetime.fromisoformat(t[:19] if len(t) > 16 else t) for t in pair) for pair in found]

def titles():
    return re.findall(r"android\.title=String \((.*)\)", sh("dumpsys notification --noredact").split("Archive")[0])

def saved():
    return {item["id"]: item for item in json.loads(sh(f"run-as {APP} cat {DATA}"))["saved"]}

def item(name, due, **more):
    return {"text": name, "id": name.lower().replace(" ", "-"), "date": due.strftime("%Y-%m-%d"),
            "time": {"hour": due.hour, "minute": due.minute, "sure": True}, **more}

def pid():
    return sh(f"pidof {APP}", check=False).strip()

def start_with(*items):
    """Saves these, opens the app once so it sets its alarm, then closes it completely (not just off the screen)."""
    sh(f"am force-stop {APP}")
    data = json.dumps({"version": 3, "saved": items, "reminderSettings": {"minutesBefore": 0}})
    sh(f"run-as {APP} sh -c 'cat > {DATA}'", input=data)
    adb("logcat", "-c")
    sh(f"am start -W -n {APP}/.MainActivity")
    time.sleep(5)
    close()
    assert f"{APP}/.remind.ReminderReceiver" in sh("dumpsys alarm"), "no alarm was set"

def close():
    sh("input keyevent HOME")
    for _ in range(20):
        time.sleep(1)
        sh(f"am kill {APP}")
        if not pid():
            return
    raise AssertionError("the app is still running")

def wait_for(due, name, extra=0):
    limit = (due - device_now()).total_seconds() + ON_TIME + extra
    print(f"  waiting for {name}, due {due:%H:%M}, now {device_now():%H:%M:%S}", flush=True)
    end = time.time() + max(limit, 5)
    while time.time() < end and not any(d == due for d, _ in sent()):
        time.sleep(1)
    match = [at for d, at in sent() if d == due]
    assert match, f"{name} never came. Log: {adb('logcat', '-d', '-s', 'Reminders:I')}"
    late = (match[0] - due).total_seconds()
    assert len(match) == 1, f"{name} came {len(match)} times"
    # Android puts it on the screen a moment after it's sent.
    for _ in range(5):
        if name in titles(): break
        time.sleep(1)
    assert name in titles(), f"{name} isn't showing, only {titles()}"
    print(f"  came {late:.0f} seconds after it was due", flush=True)
    assert 0 <= late <= ON_TIME + extra, "too late"

def boot():
    adb("reboot")
    time.sleep(5)
    adb("wait-for-device", "shell", 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done')

def see(text, seconds=20):
    """Finds words on the screen and gives back their middle."""
    end = time.time() + seconds
    while time.time() < end:
        sh("uiautomator dump /data/local/tmp/ui.xml", check=False)
        page = sh("cat /data/local/tmp/ui.xml", check=False)
        for node in re.findall(r"<node [^>]*>", page):
            if re.search(rf'(?:text|content-desc)="{text}"', node, re.I):
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1)
    raise AssertionError(f"can't see {text}. On screen: {re.findall(r'text=.([^=]+?). ', page)}")

def tap(text):
    x, y = see(text)
    sh(f"input tap {x} {y}")
    time.sleep(1.5)

def set_clock(when):
    sh(when.strftime("date %m%d%H%M%Y.%S"))
    sh("am broadcast -a android.intent.action.TIME_SET", check=False)


def closed_and_asleep():
    due = in_minutes(5)
    start_with(item("Asleep test", due), item("Tomorrow test", due + dt.timedelta(days=1)))
    # Android normally won't sleep deeply when an alarm is less than an hour away. This makes it, which is harder than real life.
    sh("cmd device_config put device_idle min_time_to_alarm 1000")
    # It also leaves deep sleep at a random moment 2 to 15 minutes before a setAlarmClock alarm. Make that 10 to 20 seconds.
    sh("cmd device_config put alarm_manager min_device_idle_fuzz 10000")
    sh("cmd device_config put alarm_manager max_device_idle_fuzz 20000")
    sh("dumpsys battery unplug")
    sh("input keyevent 223")
    sh(f"am set-standby-bucket {APP} rare")
    sh("dumpsys deviceidle enable")
    print("  " + sh("dumpsys deviceidle force-idle").strip(), "| bucket", sh(f"am get-standby-bucket {APP}").strip())
    deep = sh("dumpsys deviceidle get deep").strip()
    assert deep == "IDLE" and not pid(), f"not asleep: {deep}, app {pid()}"
    # Note when it wakes, and that nothing else woke up.
    began = device_now()
    while (due - device_now()).total_seconds() > 5 and sh("dumpsys deviceidle get deep").strip() == "IDLE":
        time.sleep(3)
    woke = device_now()
    print(f"  in deep sleep for {(woke - began).total_seconds():.0f} seconds, until {(due - woke).total_seconds():.0f} seconds before it's due", flush=True)
    assert (woke - began).total_seconds() >= 120, "not asleep for long enough to prove anything"
    assert "Asleep" in sh("dumpsys power | grep mWakefulness="), "the screen came on"
    assert not pid() and not sent(), "the app was already running"
    wait_for(due, "Asleep test")
    sh("dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard")

def done_and_snooze_buttons():
    due = in_minutes(2)
    start_with(item("Button test", due, repeat={"every": "WEEK"}))
    wait_for(due, "Button test")
    sh("cmd statusbar expand-notifications")
    see("Button test")
    screenshot("reminder-1-notification")
    tap("Snooze 10 minutes")
    assert "Button test" not in titles()
    pressed = device_now()
    # Skip most of the 10 minutes by moving the clock.
    set_clock(pressed + dt.timedelta(minutes=9))
    time.sleep(90)
    assert len(sent()) == 2 and "Button test" in titles(), f"snooze didn't come back: {sent()}"
    sh("cmd statusbar expand-notifications")
    tap("Done")
    assert "Button test" not in titles()
    assert saved()["button-test"]["date"] == (due + dt.timedelta(days=7)).strftime("%Y-%m-%d")
    sh("cmd statusbar collapse")

def tapping_opens_the_item():
    due = in_minutes(2)
    start_with(item("Tap test", due))
    wait_for(due, "Tap test")
    sh("cmd statusbar expand-notifications")
    tap("Tap test")
    see("No more reminders for this one.")
    screenshot("reminder-2-tapped")
    sh("input keyevent BACK")

def restart():
    due = in_minutes(5)
    start_with(item("Restart test", due))
    boot()
    wait_for(due, "Restart test")

def restart_and_still_locked():
    sh("locksettings set-pin 1379")
    try:
        due = in_minutes(5)
        start_with(item("Locked test", due))
        boot()
        wait_for(due, "You have a reminder", extra=30)
        assert "Locked test" not in titles()
        screenshot("reminder-3-locked")
        sh("input keyevent 224; wm dismiss-keyguard")
        time.sleep(3)
        sh("input text 1379; input keyevent ENTER")
        for _ in range(60):
            if "Locked test" in titles(): break
            time.sleep(1)
        assert "Locked test" in titles() and "You have a reminder" not in titles(), titles()
        assert saved()["locked-test"], "saved things were lost"
    finally:
        sh("locksettings clear --old 1379", check=False)

def app_update():
    due = in_minutes(3)
    start_with(item("Update test", due))
    adb("install", "-r", APK)
    wait_for(due, "Update test")

def time_zone():
    zone = sh("getprop persist.sys.timezone").strip() or "UTC"
    before = int(sh("date +%z").strip()[:3])
    new, hours = ("Asia/Dubai", 4) if before != 4 else ("UTC", 0)
    due = in_minutes(3) + dt.timedelta(hours=hours - before)
    start_with(item("Zone test", due))
    sh(f"cmd alarm set-timezone {new}")
    wait_for(due, "Zone test")
    sh(f"cmd alarm set-timezone {zone}")
    time.sleep(10)
    assert len(sent()) == 1, "came again after changing back"

def clock_change():
    due = in_minutes(60)
    start_with(item("Clock test", due))
    set_clock(due - dt.timedelta(seconds=40))
    wait_for(due, "Clock test")
    set_clock(due - dt.timedelta(seconds=40))
    time.sleep(60)
    assert len(sent()) == 1, "came again after the clock went back"
    set_clock(due - dt.timedelta(minutes=57))

def backup_with_the_real_file_picker():
    start_with(item("Backup test", in_minutes(600)))
    sh(f"am start -W -n {APP}/.MainActivity")
    tap("Settings")
    tap("Save a backup")
    screenshot("backup-1-choose-place")
    tap("Save")
    see("Saved! Your backup has 1 thing in it.")
    tap("Load a backup")
    screenshot("backup-2-choose-file")
    tap(r"brain-dump-[\d-]+\.json")
    see("It replaces everything you have now: 1 thing.")
    screenshot("backup-3-check")
    tap("Replace")
    see("Loaded! You now have 1 thing.")


# Three emulators share the work.
parts = [[closed_and_asleep, app_update, restart], [done_and_snooze_buttons, time_zone, backup_with_the_real_file_picker],
         [clock_change, tapping_opens_the_item, restart_and_still_locked]]
tests = parts[int(sys.argv[1]) - 1]
# Restarting adb as root drops the connection, and right after starting up it can take a few goes.
for _ in range(10):
    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    if sh("id -u", check=False).strip() == "0": break
assert sh("id -u").strip() == "0", "couldn't become root, which setting the clock needs"
sh(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
sh("svc wifi enable; settings put global auto_time 0; settings put global auto_time_zone 0; settings put system screen_off_timeout 1800000")
# The first start makes the app's folder.
sh(f"am start -W -n {APP}/.MainActivity")
time.sleep(8)
failed = []
for test in tests:
    print(f"== {test.__name__}", flush=True)
    try:
        test()
        print("  PASS", flush=True)
    except Exception:
        failed.append(test.__name__)
        traceback.print_exc()
        screenshot(f"failed-{test.__name__}")
        open(f"{OUT}/failed-{test.__name__}.txt", "w").write(adb("logcat", "-d", check=False)[-200_000:] + sh("dumpsys alarm", check=False)[:200_000])
print(f"REMINDERS: {len(tests) - len(failed)} of {len(tests)} passed. Failed: {', '.join(failed) or 'none'}")
sys.exit(bool(failed))
