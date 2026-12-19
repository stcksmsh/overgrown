"""Fetch the PVGIS average daily irradiance profiles used by compute.py into data/.

Run once with network; compute.py then works offline from the saved files. Only site coordinates are sent.
PVGIS 5.3 DRcalc, SARAH3 radiation, 2005-2023: for each month, the mean irradiance (W/m2) of each hour on the chosen
plane, split into global G(i), beam Gb(i) and diffuse Gd(i). Aspect: 0 = south, 90 = west, -90 = east, 180 = north.
"""
import json
import pathlib
import urllib.request

SITES = {"belgrade": (44.8, 20.5), "edinburgh": (55.95, -3.19), "seville": (37.4, -5.98)}
PLANES = {"N": (90, 180), "E": (90, -90), "S": (90, 0), "W": (90, 90), "H": (0, 0)}
URL = ("https://re.jrc.ec.europa.eu/api/v5_3/DRcalc?lat={lat}&lon={lon}&month=0&angle={angle}&aspect={aspect}"
       "&global=1&outputformat=json")

out = pathlib.Path(__file__).parent / "data"
out.mkdir(exist_ok=True)
for site, (lat, lon) in SITES.items():
    for plane, (angle, aspect) in PLANES.items():
        url = URL.format(lat=lat, lon=lon, angle=angle, aspect=aspect)
        with urllib.request.urlopen(url, timeout=60) as r:
            data = json.load(r)
        az = data["inputs"]["plane"]["fixed"]["azimuth"]["value"]
        if plane != "H" and az != float(aspect):
            raise SystemExit(f"{site} {plane}: PVGIS answered azimuth {az}, asked {aspect}")
        (out / f"{site}_{plane}.json").write_text(json.dumps(data) + "\n")
