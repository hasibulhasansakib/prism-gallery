"""Generate a realistic test library for Prism: dated + geotagged JPEGs, screenshots, duplicates, near-duplicates, videos.
Usage: python gen_samples.py <out_dir> [count]
Planted facts are written to <out_dir>/_truth.json so tests can verify results.
"""
import sys, os, random, json, math, shutil, subprocess, datetime
from PIL import Image, ImageDraw, ImageFont, ImageEnhance

out = sys.argv[1]
N = int(sys.argv[2]) if len(sys.argv) > 2 else 2400
random.seed(42)
for d in ("Camera", "Screenshots", "WhatsApp", "Trips", "Movies"):
    os.makedirs(os.path.join(out, d), exist_ok=True)

PLACES = {  # name: (lat, lon, weight)
    "Dhaka": (23.8103, 90.4125, 50), "CoxsBazar": (21.4272, 92.0058, 8), "Sylhet": (24.8949, 91.8687, 6),
    "London": (51.5074, -0.1278, 6), "Paris": (48.8566, 2.3522, 5), "Tokyo": (35.6762, 139.6503, 5),
    "NewYork": (40.7128, -74.0060, 4), "Sydney": (-33.8688, 151.2093, 3),
}
names = list(PLACES); weights = [PLACES[n][2] for n in names]
font = ImageFont.load_default()
try:
    font = ImageFont.truetype("arial.ttf", 64)
except Exception:
    pass

def deg(v):
    v = abs(v); d = int(v); m = int((v - d) * 60); s = round(((v - d) * 60 - m) * 60 * 100)
    return (float(d), float(m), s / 100.0)

def make_img(seed, w=1200, h=900, label=""):
    r = random.Random(seed)
    img = Image.new("RGB", (w, h))
    px = img.load()
    c1 = (r.randint(20, 235), r.randint(20, 235), r.randint(20, 235)); c2 = (r.randint(20, 235), r.randint(20, 235), r.randint(20, 235))
    for y in range(0, h, 1):
        t = y / h
        row = tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3))
        for x in range(0, w, 1):
            px[x, y] = row
    dr = ImageDraw.Draw(img)
    for _ in range(r.randint(5, 12)):
        x0 = r.randint(0, w); y0 = r.randint(0, h); s = r.randint(60, 380)
        col = (r.randint(0, 255), r.randint(0, 255), r.randint(0, 255))
        if r.random() < .5: dr.ellipse([x0, y0, x0 + s, y0 + s], fill=col)
        else: dr.rectangle([x0, y0, x0 + s, y0 + int(s * .7)], fill=col)
    dr.text((40, h - 110), label, fill=(255, 255, 255), font=font)
    return img

def save(img, path, dt, place=None, make="Prism Test", model="Cam 1"):
    ex = Image.Exif()
    ex[0x010F] = make; ex[0x0110] = model
    ex[0x0132] = dt.strftime("%Y:%m:%d %H:%M:%S")
    exif_ifd = ex.get_ifd(0x8769); exif_ifd[0x9003] = dt.strftime("%Y:%m:%d %H:%M:%S"); exif_ifd[0x829A] = 1/125; exif_ifd[0x829D] = 1.8; exif_ifd[0x8827] = 200
    if place:
        lat, lon = place
        g = ex.get_ifd(0x8825)
        g[1] = "N" if lat >= 0 else "S"; g[2] = deg(lat); g[3] = "E" if lon >= 0 else "W"; g[4] = deg(lon)
    img.save(path, "JPEG", quality=88, exif=ex)
    ts = dt.timestamp(); os.utime(path, (ts, ts))

truth = {"exact_groups": [], "near_groups": [], "screenshots": 0, "places": {}, "geotagged": 0, "videos": 0, "total_images": 0}
now = datetime.datetime(2026, 12, 1)
files = []
for i in range(N):
    days = int(random.random() ** 1.6 * 365 * 6)
    dt = now - datetime.timedelta(days=days, hours=random.randint(0, 23), minutes=random.randint(0, 59), seconds=random.randint(0, 59))
    pl = None
    if random.random() < 0.55:
        n = random.choices(names, weights)[0]; la, lo, _ = PLACES[n]
        pl = (la + random.uniform(-.02, .02), lo + random.uniform(-.02, .02)); truth["places"][n] = truth["places"].get(n, 0) + 1; truth["geotagged"] += 1
    folder = random.choices(["Camera", "WhatsApp", "Trips"], [70, 20, 10])[0]
    name = f"IMG_{dt:%Y%m%d}_{dt:%H%M%S}_{i:04d}.jpg" if folder != "WhatsApp" else f"IMG-{dt:%Y%m%d}-WA{i:04d}.jpg"
    p = os.path.join(out, folder, name)
    save(make_img(i, label=f"#{i}  {dt:%Y-%m-%d}"), p, dt, pl)
    files.append((p, dt, pl, i))
truth["total_images"] = N

# exact duplicates: copy 20 random files (new name, same bytes)
for k in range(20):
    src, dt, pl, i = random.choice(files)
    dst = os.path.join(out, "Camera", f"DUP_{k:02d}_" + os.path.basename(src))
    shutil.copy2(src, dst)
    truth["exact_groups"].append([os.path.basename(src), os.path.basename(dst)])
# near duplicates: 15 sets of 3 (slight brightness/scale changes = burst-like)
for k in range(15):
    base = make_img(100000 + k, label=f"NEAR {k}")
    dt = now - datetime.timedelta(days=random.randint(1, 900))
    grp = []
    for j in range(3):
        im = ImageEnhance.Brightness(base).enhance(1 + (j - 1) * 0.04)
        if j == 2: im = im.resize((1080, 810))
        nm = f"BURST_{k:02d}_{j}.jpg"; save(im, os.path.join(out, "Camera", nm), dt + datetime.timedelta(seconds=j))
        grp.append(nm)
    truth["near_groups"].append(grp)
# screenshots
for k in range(60):
    dt = now - datetime.timedelta(days=random.randint(0, 700))
    save(make_img(200000 + k, 1080, 2400, f"Screenshot {k}"), os.path.join(out, "Screenshots", f"Screenshot_{dt:%Y%m%d-%H%M%S}_{k}.jpg"), dt)
truth["screenshots"] = 60
# videos via ffmpeg
for k in range(12):
    dur = random.choice([4, 6, 9, 15]); dt = now - datetime.timedelta(days=random.randint(0, 1200))
    f = os.path.join(out, "Movies" if k % 3 == 0 else "Camera", f"VID_{dt:%Y%m%d}_{k:02d}.mp4")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", f"testsrc2=size=720x1280:rate=30:duration={dur}", "-f", "lavfi", "-i", f"sine=frequency={300+k*40}:duration={dur}",
                    "-c:v", "libx264", "-pix_fmt", "yuv420p", "-preset", "veryfast", "-c:a", "aac", "-shortest", "-metadata", f"creation_time={dt:%Y-%m-%dT%H:%M:%S}", f], check=True)
    ts = dt.timestamp(); os.utime(f, (ts, ts)); truth["videos"] += 1
# one large file (> 50 MB)
big = os.path.join(out, "Movies", "BIG_clip.mp4")
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1920x1080:rate=30:duration=12", "-c:v", "libx264", "-b:v", "45M", "-minrate", "45M", "-maxrate", "45M", "-bufsize", "20M", "-pix_fmt", "yuv420p", big], check=True)
truth["videos"] += 1
json.dump(truth, open(os.path.join(out, "_truth.json"), "w"), indent=1)
print("done", truth["total_images"], "images,", truth["videos"], "videos")
