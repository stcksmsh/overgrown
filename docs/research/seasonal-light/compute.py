"""Recompute every computed table in docs/research/seasonal-light.md from the saved PVGIS data, offline.

    python3 docs/research/seasonal-light/compute.py          # exit 1 if any table in the document differs
    python3 docs/research/seasonal-light/compute.py --write  # rewrite the tables in the document

Each table sits in the document between <!-- compute.py:NAME --> and <!-- /compute.py:NAME -->.
Solar geometry follows FAO-56 eq. 21, 24 and 34 exactly as engine Solar.kt does (day of year over 365).
"""
import json
import math
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).parent
DOC = HERE.parent / "seasonal-light.md"

SITES = {"belgrade": 44.8, "edinburgh": 55.95, "seville": 37.4}
PLANES = ["N", "E", "S", "W", "H"]
WINDOWS = ["N", "E", "S", "W"]
ASPECT = {"N": 180, "E": -90, "S": 0, "W": 90}  # PVGIS convention: 0 = south, 90 = west, -90 = east
MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
DAYS = [31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
FIRST = [sum(DAYS[:i]) + 1 for i in range(12)]
JUN, DEC = 5, 11
SOLSTICE_JUN, SOLSTICE_DEC = 172, 355  # 21 June, 21 December

# Engine values the comparison uses (Coefficients.kt).
INDOOR_LIGHT_EXPONENT = 0.8
LOGK_INITIAL_SD = 0.5
PROCESS_VARIANCE_PER_DAY = 0.0001
GSC = 0.082  # solar constant, MJ m-2 min-1 (FAO-56 eq. 21)


def declination(j):
    return 0.409 * math.sin(2 * math.pi * j / 365 - 1.39)


def inverse_distance(j):
    return 1 + 0.033 * math.cos(2 * math.pi * j / 365)


def sunset_angle(lat, j):
    return math.acos(max(-1.0, min(1.0, -math.tan(math.radians(lat)) * math.tan(declination(j)))))


def ra(lat, j):
    """Extraterrestrial radiation on a horizontal plane, MJ m-2 day-1 (FAO-56 eq. 21)."""
    phi, d, ws = math.radians(lat), declination(j), sunset_angle(lat, j)
    return 24 * 60 / math.pi * GSC * inverse_distance(j) * (
        ws * math.sin(phi) * math.sin(d) + math.cos(phi) * math.cos(d) * math.sin(ws))


def day_length(lat, j):
    """FAO-56 eq. 34, hours."""
    return 24 / math.pi * sunset_angle(lat, j)


def ra_vertical(lat, j, aspect, steps=1440):
    """Extraterrestrial beam on a vertical plane, MJ m-2 day-1: GSC x dr x the sum of cos(incidence) over the minutes
    the sun is above the horizon and in front of the plane. cos(incidence) on a vertical plane is the sun vector's
    horizontal component along the plane's outward normal."""
    phi, d = math.radians(lat), declination(j)
    a = math.radians(aspect)
    normal_east, normal_north = -math.sin(a), -math.cos(a)
    total = 0.0
    for k in range(steps):
        h = math.radians((k + 0.5) / steps * 360 - 180)
        if math.sin(phi) * math.sin(d) + math.cos(phi) * math.cos(d) * math.cos(h) <= 0:
            continue
        east = -math.cos(d) * math.sin(h)
        north = math.cos(phi) * math.sin(d) - math.sin(phi) * math.cos(d) * math.cos(h)
        total += max(0.0, east * normal_east + north * normal_north)
    return GSC * inverse_distance(j) * total * 1440 / steps


def month_mean(f):
    return [sum(f(j) for j in range(FIRST[m], FIRST[m] + DAYS[m])) / DAYS[m] for m in range(12)]


def pvgis(site, plane, key):
    """Mean daily irradiation per month, kWh m-2 day-1: the sum of PVGIS's 24 hourly mean irradiances."""
    rows = json.loads((HERE / f"pvgis_{site}_{plane}.json").read_text())["outputs"]["daily_profile"]
    return [sum(r[key] for r in rows if r["month"] == m + 1) / 1000 for m in range(12)]


def term(ratio):
    return ratio ** INDOOR_LIGHT_EXPONENT


def carry(truth, model):
    """Worst light-term error from carrying a reading from one month to another: read in the month where the model
    is most too high relative to the truth, predict the month where it is most too low."""
    r = [math.log(t / m) for t, m in zip(truth, model, strict=True)]
    return term(math.exp(max(r) - min(r)))


def geometric(w, ra_h, ra_v):
    """Option G: w x the extraterrestrial beam on the vertical plane + Ra. w = 0 is option B."""
    return [w * v + h for v, h in zip(ra_v, ra_h, strict=True)]


GLOBAL, DIFFUSE, RA, DL, RAV = {}, {}, {}, {}, {}
for s, lat in SITES.items():
    RA[s] = month_mean(lambda j, lat=lat: ra(lat, j))
    DL[s] = month_mean(lambda j, lat=lat: day_length(lat, j))
    for p in PLANES:
        GLOBAL[s, p] = pvgis(s, p, "G(i)")
        DIFFUSE[s, p] = pvgis(s, p, "Gd(i)")
        RAV[s, p] = month_mean(lambda j, lat=lat, p=p: ra_vertical(lat, j, ASPECT[p])) if p in ASPECT else RA[s]


def jd(xs):
    return xs[JUN] / xs[DEC]


def fit_w(keys):
    """The w in 0.00-3.00 (step 0.01) that minimises the summed squared log carry error over the site-window pairs.
    In-sample: the same pairs are then scored."""
    best = None
    for k in range(301):
        w = k / 100
        err = sum(math.log(carry(GLOBAL[s, p], geometric(w, RA[s], RAV[s, p]))) ** 2 for s, p in keys)
        if best is None or err < best[1]:
            best = (w, err)
    return best[0]


W_ALL = fit_w([(s, p) for s in SITES for p in WINDOWS])
W_SITE = {s: fit_w([(s, p) for p in WINDOWS]) for s in SITES}
W_DIR = {p: fit_w([(s, p) for s in SITES]) for p in WINDOWS}
W_LOSO = {s: fit_w([(o, p) for o in SITES if o != s for p in WINDOWS]) for s in SITES}
MODEL_G = {(s, p): geometric(W_ALL, RA[s], RAV[s, p]) if p in ASPECT else RA[s] for s in SITES for p in PLANES}
MODEL_D = {(s, p): geometric(W_DIR[p], RA[s], RAV[s, p]) if p in ASPECT else RA[s] for s in SITES for p in PLANES}
NOT_SURE = {s: [sum(MODEL_G[s, p][m] for p in WINDOWS) / 4 for m in range(12)] for s in SITES}
NOT_SURE_D = {s: [sum(MODEL_D[s, p][m] for p in WINDOWS) / 4 for m in range(12)] for s in SITES}
# G-NS: the sun term on north and south windows only, one w fitted on those six pairs; east and west stay on Ra (B).
SUN_WINDOWS = ["N", "S"]
W_NS = fit_w([(s, p) for s in SITES for p in SUN_WINDOWS])
W_NS_LOSO = {s: fit_w([(o, p) for o in SITES if o != s for p in SUN_WINDOWS]) for s in SITES}


def ns_curve(w, s, p):
    return geometric(w if p in SUN_WINDOWS else 0.0, RA[s], RAV[s, p])


MODEL_NS = {(s, p): ns_curve(W_NS, s, p) if p in ASPECT else RA[s] for s in SITES for p in PLANES}
NOT_SURE_NS = {s: [sum(MODEL_NS[s, p][m] for p in WINDOWS) / 4 for m in range(12)] for s in SITES}


def table(header, rows):
    out = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    out += ["| " + " | ".join(r) + " |" for r in rows]
    return "\n".join(out)


def t_irradiation():
    rows = [[s.capitalize(), p] + [f"{x:.2f}" for x in GLOBAL[s, p]] + [f"{jd(GLOBAL[s, p]):.2f}"]
            for s in SITES for p in PLANES]
    return table(["site", "plane"] + MONTHS + ["Jun/Dec"], rows)


def t_curves():
    rows = []
    for s in SITES:
        curves = [("day length, h", DL[s]), ("Ra", RA[s])] + [(f"Rv {p}", RAV[s, p]) for p in WINDOWS]
        for name, xs in curves:
            ratio = f"{jd(xs):.2f}" if xs[DEC] > 0 else "-"
            rows.append([s.capitalize(), name] + [f"{x:.1f}" for x in xs] + [ratio])
    return table(["site", "curve"] + MONTHS + ["Jun/Dec"], rows)


def t_ratios():
    rows = []
    for s in SITES:
        for p in PLANES:
            truth = term(jd(GLOBAL[s, p]))
            today, b, g = term(jd(DL[s])), term(jd(RA[s])), term(jd(MODEL_G[s, p]))
            d, ns = term(jd(MODEL_D[s, p])), term(jd(MODEL_NS[s, p]))
            rows.append([s.capitalize(), p, f"{jd(GLOBAL[s, p]):.2f}", f"{jd(DIFFUSE[s, p]):.2f}", f"{truth:.2f}",
                         f"{today:.2f}", f"{b:.2f}", f"{g:.2f}", f"{d:.2f}",
                         f"{truth / today:.2f}", f"{truth / b:.2f}", f"{truth / g:.2f}", f"{truth / d:.2f}",
                         f"{truth / ns:.2f}"])
    return table(["site", "plane", "PVGIS Jun/Dec", "diffuse only", "true term", "today term", "B term", "G term",
                  "G-dir term", "miss today", "miss B", "miss G", "miss G-dir", "miss G-NS"], rows)


def t_solstice():
    rows = []
    for s, lat in SITES.items():
        dl = day_length(lat, SOLSTICE_JUN) / day_length(lat, SOLSTICE_DEC)
        r = ra(lat, SOLSTICE_JUN) / ra(lat, SOLSTICE_DEC)
        rows.append([s.capitalize(), f"{dl:.2f}", f"{term(dl):.2f}", f"{r:.2f}", f"{term(r):.2f}"])
    return table(["site", "day length 21 Jun / 21 Dec", "today term", "Ra 21 Jun / 21 Dec", "B term"], rows)


def t_fit():
    rows = [["all 12 site-windows", f"{W_ALL:.2f}"]]
    rows += [[f"{s.capitalize()} only", f"{W_SITE[s]:.2f}"] for s in SITES]
    rows += [[f"{p} windows only (G-dir)", f"{W_DIR[p]:.2f}"] for p in WINDOWS]
    rows += [[f"all but {s.capitalize()}", f"{W_LOSO[s]:.2f}"] for s in SITES]
    rows += [["N and S windows, all sites (G-NS)", f"{W_NS:.2f}"]]
    rows += [[f"N and S windows, all but {s.capitalize()}", f"{W_NS_LOSO[s]:.2f}"] for s in SITES]
    return table(["fitted on", "w"], rows)


def t_holdout():
    """Each site scored with the w fitted on the other two."""
    rows = []
    for s in SITES:
        for p in WINDOWS:
            g = GLOBAL[s, p]
            held = geometric(W_LOSO[s], RA[s], RAV[s, p])
            held_ns = ns_curve(W_NS_LOSO[s], s, p)
            rows.append([s.capitalize(), p, f"{carry(g, RA[s]):.2f}", f"{W_LOSO[s]:.2f}",
                         f"{carry(g, MODEL_G[s, p]):.2f}", f"{carry(g, held):.2f}", f"{W_NS_LOSO[s]:.2f}",
                         f"{carry(g, MODEL_NS[s, p]):.2f}", f"{carry(g, held_ns):.2f}"])
    return table(["held-out site", "window", "B", "G w, other two", "G in-sample", "G held out",
                  "G-NS w, other two", "G-NS in-sample", "G-NS held out"], rows)


def t_carry():
    rows = []
    for s in SITES:
        for p in PLANES:
            g = GLOBAL[s, p]
            rows.append([s.capitalize(), p, f"{carry(g, DL[s]):.2f}", f"{carry(g, RA[s]):.2f}",
                         f"{carry(g, MODEL_G[s, p]):.2f}", f"{carry(g, MODEL_D[s, p]):.2f}",
                         f"{carry(g, MODEL_NS[s, p]):.2f}",
                         f"{carry(g, NOT_SURE[s]):.2f}" if p in ASPECT else "-",
                         f"{carry(g, NOT_SURE_NS[s]):.2f}" if p in ASPECT else "-"])
    return table(["site", "true plane", "today", "B", "G", "G-dir", "G-NS", "G Not sure", "G-NS Not sure"], rows)


def t_own():
    """Each model with the right direction: worst and rms carry over the 12 site-windows."""
    rows = []
    for name, model in [("today", lambda s, _p: DL[s]), ("B", lambda s, _p: RA[s]), ("G", lambda s, p: MODEL_G[s, p]),
                        ("G-dir", lambda s, p: MODEL_D[s, p]), ("G-NS", lambda s, p: MODEL_NS[s, p])]:
        errs = [math.log(carry(GLOBAL[s, p], model(s, p))) for s in SITES for p in WINDOWS]
        rms = math.exp(math.sqrt(sum(e * e for e in errs) / len(errs)))
        rows.append([name, f"{math.exp(max(errs)):.2f}", f"{rms:.2f}"])
    return table(["model, direction known", "worst carry, 12 site-windows", "rms carry"], rows)


def t_not_sure():
    rows = []
    for name, model in [("today (day length)", lambda s: DL[s]), ("B (Ra)", lambda s: RA[s]),
                        ("G average of N, E, S, W", lambda s: NOT_SURE[s]),
                        ("G-dir average of N, E, S, W", lambda s: NOT_SURE_D[s]),
                        ("G-NS average of N, E, S, W", lambda s: NOT_SURE_NS[s])]:
        errs = [math.log(carry(GLOBAL[s, p], model(s))) for s in SITES for p in WINDOWS]
        rms = math.exp(math.sqrt(sum(e * e for e in errs) / len(errs)))
        rows.append([name, f"{math.exp(max(errs)):.2f}", f"{rms:.2f}"])
    return table(["Not sure uses", "worst carry, 12 site-directions", "rms carry"], rows)


def t_geometry():
    rows = []
    for s, lat in SITES.items():
        cells = [s.capitalize()]
        for j in (SOLSTICE_DEC, SOLSTICE_JUN):
            elev = 90 - abs(lat - math.degrees(declination(j)))
            cells += [f"{elev:.1f}", f"{1 / math.tan(math.radians(elev)):.2f}"]
        rows.append(cells)
    return table(["site", "noon sun 21 Dec, deg", "beam depth per m, Dec", "noon sun 21 Jun, deg",
                  "beam depth per m, Jun"], rows)


def amplitude(s, p):
    """b: the window's seasonal swing in units of Ra's, ln(Jun/Dec) over ln(Ra Jun/Dec)."""
    return math.log(jd(GLOBAL[s, p])) / math.log(jd(RA[s]))


def t_amplitude():
    rows = [[s.capitalize()] + [f"{amplitude(s, p):.2f}" for p in PLANES] for s in SITES]
    return table(["site"] + PLANES, rows)


def posterior_sd_b(start, interval, obs_sd, days, lat=SITES["belgrade"], prior_b_sd=0.5):
    """Linear Kalman filter on (log K, b) for log use = log K + b x(t), x(t) = 0.8 ln(Ra(t) / Ra(start)), one
    answer every `interval` days with Gaussian error obs_sd, log K drifting at the engine's process variance.
    Covariance only: it does not depend on the answers."""
    p00, p01, p11 = LOGK_INITIAL_SD ** 2, 0.0, prior_b_sd ** 2
    r0 = ra(lat, start)
    for t in range(1, days + 1):
        p00 += PROCESS_VARIANCE_PER_DAY
        if t % interval:
            continue
        j = (start + t - 1) % 365 + 1
        x = INDOOR_LIGHT_EXPONENT * math.log(ra(lat, j) / r0)
        s = p00 + 2 * x * p01 + x * x * p11 + obs_sd ** 2
        k0, k1 = (p00 + x * p01) / s, (p01 + x * p11) / s
        p00, p01, p11 = p00 - k0 * (p00 + x * p01), p01 - k0 * (p01 + x * p11), p11 - k1 * (p01 + x * p11)
    return math.sqrt(p11)


def t_learn_prior():
    rows = []
    for prior in (0.25, 0.5, 1.0):
        for interval in (7, 14):
            sd120 = posterior_sd_b(SOLSTICE_DEC, interval, 0.5, 120, prior_b_sd=prior)
            sd365 = posterior_sd_b(SOLSTICE_DEC, interval, 0.5, 365, prior_b_sd=prior)
            rows.append([f"{prior:.2f}", str(interval), f"{sd120:.2f}", f"{sd120 / prior:.2f}", f"{sd365:.2f}",
                         f"{1.0 / sd120:.1f}", f"{1.0 / sd365:.1f}"])
    return table(["prior sd(b)", "days between answers", "sd(b) day 120", "share of prior left", "sd(b) day 365",
                  "S-N gap / sd, day 120", "S-N gap / sd, day 365"], rows)


SOUTHERN = {"Sydney": -33.9, "Belgrade mirrored": -44.8}


def t_southern():
    """No PVGIS data south of the equator here: the curves only, to show they mirror."""
    rows = []
    for name, lat in SOUTHERN.items():
        r = month_mean(lambda j, lat=lat: ra(lat, j))
        cells = [name, f"{lat:.1f}", f"{jd(r):.2f}"]
        for p in WINDOWS:
            v = month_mean(lambda j, lat=lat, p=p: ra_vertical(lat, j, ASPECT[p]))
            cells.append(f"{jd(geometric(W_ALL, r, v)):.2f}")
        rows.append(cells)
    return table(["site", "latitude", "Ra Jun/Dec"] + [f"G {p} Jun/Dec" for p in WINDOWS], rows)


def t_polar():
    rows = []
    for lat in (60.0, 65.0, 66.0, 66.5, 67.0):
        low = min(ra(lat, j) for j in range(1, 366))
        rows.append([f"{lat:.1f}", f"{low:.2f}"])
    return table(["latitude", "lowest daily Ra in the year, MJ/m²"], rows)


def t_learn():
    rows = []
    for start, label in [(SOLSTICE_DEC, "21 Dec"), (80, "21 Mar"), (SOLSTICE_JUN, "21 Jun")]:
        for interval in (7, 14):
            for obs_sd in (0.5, 1.0):
                rows.append([label, str(interval), f"{obs_sd:.1f}",
                             f"{posterior_sd_b(start, interval, obs_sd, 120):.2f}",
                             f"{posterior_sd_b(start, interval, obs_sd, 365):.2f}"])
    return table(["added", "days between answers", "answer error, log", "sd(b) day 120", "sd(b) day 365"], rows)


TABLES = {
    "irradiation": t_irradiation, "curves": t_curves, "solstice": t_solstice, "ratios": t_ratios, "fit": t_fit, "carry": t_carry,
    "not-sure": t_not_sure, "geometry": t_geometry, "amplitude": t_amplitude, "learn": t_learn,
    "learn-prior": t_learn_prior, "holdout": t_holdout, "southern": t_southern, "polar": t_polar, "own": t_own,
}


def main():
    doc = DOC.read_text()
    failed = []
    for name, make in TABLES.items():
        want = make() + "\n"
        pattern = re.compile(rf"(<!-- compute.py:{name} -->\n)(.*?)(<!-- /compute.py:{name} -->)", re.DOTALL)
        found = pattern.search(doc)
        if found is None:
            failed.append(f"{name}: markers missing")
            continue
        if found.group(2) != want:
            if "--write" in sys.argv:
                doc = doc[:found.start(2)] + want + doc[found.end(2):]
            else:
                failed.append(f"{name}: differs\n{want}")
    if "--write" in sys.argv:
        DOC.write_text(doc)
    if failed:
        sys.stderr.write("\n".join(failed) + "\n")
        sys.exit(1)
    sys.stdout.write(f"{len(TABLES)} tables match {DOC.name}\n")


if __name__ == "__main__":
    main()
