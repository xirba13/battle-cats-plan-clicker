"""Makes the pictures that the stand-in shows, all 1600x900:  python prepare.py <screenshots> <recording> <output folder>

<screenshots> is the folder for BC_SCREENSHOTS, and <recording> the file for BC_RECORDING. Then copy the output folder to
/data/local/tmp/standin, together with plan.json and settings.txt; see GameActivity.
"""
import sys
from pathlib import Path

import cv2
import numpy as np

shots, recording, out = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
out.mkdir(parents=True, exist_ok=True)
listed = Path(__file__).parent.parent / "vision/src/testFixtures/resources/screenshots.tsv"
files = {}
for line in listed.read_text(encoding="utf-8").splitlines():
    name, shown = line.split("\t")
    if name.startswith("emulator/"):
        # The storage has its own message for a trade.
        files.setdefault("traded-all" if shown == "traded" and name.startswith("emulator/10/") else shown, name)


def screenshot(shown):
    # They include the emulator window's frame.
    return cv2.imdecode(np.fromfile(shots / files[shown], np.uint8), cv2.IMREAD_COLOR)[40:940, 1:1601].copy()


def frame(seconds):
    video.set(cv2.CAP_PROP_POS_MSEC, seconds * 1000)
    ok, picture = video.read()
    assert ok, seconds
    return cv2.resize(picture[46:1080, 41:1879], (1600, 900), interpolation=cv2.INTER_AREA)


def last_digit(picture):
    """Where the last digit begins, measured from the end of the black pill like PILL_ROWS in ScreenReader."""
    for row, to_digit in ((839, 47), (838, 45), (840, 49), (891, 43), (892, 41)):
        light = [int(x) for x in np.flatnonzero(picture[row].max(axis=1) >= 45)]
        for start, end in zip(light, light[1:]):
            if 151 <= end - start - 1 <= 209:
                return end - to_digit
    raise ValueError("no ticket count")


def save(name, picture):
    cv2.imwrite(str(out / f"{name}.png"), picture)


video = cv2.VideoCapture(recording)
# All four with the same tabs.
rolls = {"np": frame(0.3), "ce": frame(36.2), "lt": frame(46.5), "ltg": frame(48.5)}
counts = [(screenshot("roll np 728"), "728"), (screenshot("roll np 629"), "629"), (screenshot("roll ltg 3"), "3"), (rolls["np"], "455"), (frame(56.8), "610")]
digits = {}
for picture, count in counts:
    for i, digit in enumerate(reversed(count)):
        x = last_digit(picture) - 41 * i
        digits.setdefault(digit, picture[838:892, x - 4:x + 38].copy())
for digit, picture in digits.items():
    save(f"digit-{digit}", picture)

places = []
for banner, picture in rolls.items():
    x = last_digit(picture)
    places.append(f"{banner}={x}")
    picture[838:892, x - 86:x + 38] = 0  # the stand-in writes its own number there
    save(f"roll-{banner}", picture)
    # With one ticket "Try once!" is where "Try 10 times!" was, and with none it's grey.
    button = picture[655:820, 860:1220].copy()
    picture[655:820, 860:1600] = frame(51 if banner.startswith("lt") else 15)[655:820, 860:1600]
    picture[655:820, 1232:1592] = button
    save(f"roll-{banner}-1", picture)
    picture[655:820, 1232:1592] = button * 0.6
    save(f"roll-{banner}-0", picture)
(out / "digits.txt").write_text("\n".join(places) + "\n")

for shown in files:
    kind, _, item = shown.partition(" ")
    if kind == "result":
        save(f"result-{item}", screenshot(shown))
    elif not item:
        save(kind, screenshot(shown))
# Grey buttons, as I have no screenshots of them.
storage, use, exchange = screenshot("storage"), (slice(836, 892), slice(500, 760)), (slice(836, 892), slice(760, 1180))
for name, grey in (("-no-use", [use]), ("-no-exchange", [exchange]), ("-no-use-no-exchange", [use, exchange])):
    picture = storage.copy()
    for button in grey:
        picture[button] = picture[button] * 0.5
    save("storage" + name, picture)
picture = screenshot("use-all")
picture[495:592, 1000:1370] = picture[495:592, 1000:1370] * 0.5
save("use-all-no-trade", picture)
for i in range(5):
    save(f"rolling-{i}", frame(14 + i))
popup = (rolls["np"] * 0.35).astype(np.uint8)
cv2.rectangle(popup, (300, 300), (1300, 560), (30, 30, 30), -1)
cv2.rectangle(popup, (304, 304), (1296, 556), (255, 255, 255), 3)
cv2.putText(popup, "Connection error", (520, 450), cv2.FONT_HERSHEY_SIMPLEX, 2, (255, 255, 255), 4)
save("popup", popup)
print("digits", sorted(digits), "places", places, "pictures", len(list(out.glob("*.png"))))
