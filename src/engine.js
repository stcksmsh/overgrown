// "One plant, one summer": the engine's own day-by-day trace for one simulated plant, animated.
// Every number comes from src/engine-trace.json, written by tools/engine-trace/Trace.kt from the engine on main and
// checked by tools/engine-trace/validate.mjs. Only the drawing is made up: the sky, the hand, the can and Boris.
import trace from "./engine-trace.json";

const poseFiles = import.meta.glob("./boris/*.svg", { query: "?raw", import: "default", eager: true });
const POSES = Object.fromEntries(Object.entries(poseFiles).map(([k, v]) => [k.slice(8, -4), v.replace(/<svg[^>]*>|<\/svg>/g, "")]));

const NS = "http://www.w3.org/2000/svg";
const days = trace.days;
const LAST = days.length - 1;
const DRY = trace.dryFraction;
const HEAT_C = 32; // Coefficients.HEAT_ALERT_MAX_C: the engine's heat alert

const root = document.getElementById("engine");
const scene = document.getElementById("eng-scene");
const chart = document.getElementById("eng-chart");
const dateEl = document.getElementById("eng-date");
const captionEl = document.getElementById("eng-caption");
const playBtn = document.getElementById("eng-play");
const scrub = document.getElementById("eng-day");
const guessBar = document.getElementById("eng-guess");
const realBar = document.getElementById("eng-real");
const rulesEl = document.getElementById("eng-rules");
root.style.setProperty("--dry", 1 - DRY);
scrub.max = LAST;

const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");
const dark = window.matchMedia("(prefers-color-scheme: dark)");

// The app's words (app/src/main/res/values/strings_checkin.xml, Texts.soilWords for a plant that dries its top part;
// the Today card offers all four, Texts.todaySoilAnswers).
const ANSWER = {
  too_wet: "Top still damp",
  ok: "Top 3\u00A0cm dry, damp below",
  dry: "Dry past 3\u00A0cm, pot not light",
  bone_dry: "Dry through, pot light",
};
// Texts.roundDose: what "Water about N ml" shows.
const roundDose = (ml) => (ml < 100 ? Math.max(10, Math.floor((ml + 5) / 10) * 10) : Math.floor((ml + 25) / 50) * 50);
const pct = (depletion) => `${Math.round((1 - depletion) * 100)}\u00A0%`;

// ---- the scene ----
const STARS = [[60, 40], [140, 90], [250, 30], [330, 70], [470, 45], [560, 95], [610, 30], [400, 110]];
scene.innerHTML = `
  <rect id="s-sky" width="640" height="340"/>
  <g id="s-stars" fill="#fff">${STARS.map(([x, y]) => `<circle cx="${x}" cy="${y}" r="1.8"/>`).join("")}</g>
  <circle id="s-sun" r="22" fill="#F2B632"/>
  <g id="s-moon"><circle r="16" fill="#EEF0EC"/><circle r="14" cx="7" cy="-4" id="s-moon-cut"/></g>
  <g id="s-cloud">
    <g id="s-rain" stroke="#5B8FC4" stroke-width="3" stroke-linecap="round"></g>
    <path id="s-cloud-a" d="M0 40a22 22 0 0 1 22-22a30 30 0 0 1 56-6a24 24 0 0 1 42 28Z"/>
    <path id="s-cloud-b" d="M90 70a18 18 0 0 1 18-18a24 24 0 0 1 46-4a20 20 0 0 1 34 22Z"/>
  </g>
  <rect id="s-ground" y="292" width="640" height="48"/>
  <rect id="s-edge" y="292" width="640" height="4"/>
  <svg id="s-boris" x="190" y="36" width="260" height="260" viewBox="0 0 720 720"></svg>
  <g id="s-can" fill="#F2B632">
    <g id="s-pour" fill="#5B8FC4"></g>
    <path d="M0 0h54v38a6 6 0 0 1-6 6h-42a6 6 0 0 1-6-6Z"/>
    <path d="M2 8L-40 -22" stroke="#F2B632" stroke-width="8" stroke-linecap="round"/>
    <path d="M10 0a17 17 0 0 1 34 0" fill="none" stroke="#C9921F" stroke-width="6"/>
  </g>
  <g id="s-hand">
    <rect x="-13" y="-120" width="30" height="70" rx="6" fill="#3B5B8C"/>
    <rect x="-16" y="-58" width="36" height="40" rx="14" fill="#D9A37A"/>
    <rect x="-4" y="-30" width="11" height="34" rx="5.5" fill="#D9A37A"/>
  </g>
  <rect id="s-night" width="640" height="340" fill="#0B1424" pointer-events="none"/>
  <g id="s-bubble">
    <path d="M14 0h222a14 14 0 0 1 14 14v52a14 14 0 0 1-14 14h-150l-18 16v-16h-54a14 14 0 0 1-14-14v-52a14 14 0 0 1 14-14Z" fill="#FFFFFF" stroke="#1A1E1C" stroke-width="2"/>
    <text text-anchor="middle" font-size="19" font-weight="700" fill="#1A1E1C"><tspan id="s-ans1" x="125" y="34"></tspan><tspan id="s-ans2" x="125" y="58"></tspan></text>
  </g>
  <g id="s-badge" transform="translate(14 14)">
    <rect id="s-badge-bg" width="200" height="54" rx="12" fill="#FFFFFF" fill-opacity="0.92"/>
    <rect id="s-mode-bg" x="8" y="8" width="64" height="18" rx="9"/>
    <text id="s-mode" x="40" y="21.5" text-anchor="middle" font-size="12" font-weight="700" fill="#1A1E1C"></text>
    <text id="s-range" x="10" y="44" font-size="14" font-weight="600" fill="#1A1E1C"></text>
  </g>`;
const $ = (id) => scene.querySelector(`#${id}`);
const sky = $("s-sky"), stars = $("s-stars"), sun = $("s-sun"), moon = $("s-moon"), moonCut = $("s-moon-cut");
const cloud = $("s-cloud"), rainG = $("s-rain"), can = $("s-can"), pour = $("s-pour"), hand = $("s-hand");
const bubble = $("s-bubble"), ans1 = $("s-ans1"), ans2 = $("s-ans2"), night = $("s-night"), borisEl = $("s-boris");
const badge = $("s-badge"), badgeBg = $("s-badge-bg"), modeBg = $("s-mode-bg"), modeText = $("s-mode"), rangeText = $("s-range");

const RAIN_DROPS = Array.from({ length: 22 }, (_, k) => [10 + ((k * 37) % 170), (k * 53) % 120]);
rainG.innerHTML = RAIN_DROPS.map(() => `<line x1="0" y1="0" x2="-4" y2="12"/>`).join("");
const rainLines = [...rainG.children];
pour.innerHTML = Array.from({ length: 6 }, () => `<circle r="3.5"/>`).join("");
const pourDrops = [...pour.children];

// Light and dark palettes for the illustration: in dark mode the scene keeps a night tone even by day.
const PALETTE = {
  light: { night: "#22304A", day: "#CFE3F3", wetDay: "#B9C7D3", ground: "#C9D6BF", edge: "#B3C4A6", cloudA: "#E6EAEE", cloudB: "#D2D8DE", dim: 0.38, badge: "#FFFFFF", badgeInk: "#1A1E1C" },
  dark: { night: "#0E1626", day: "#3A5272", wetDay: "#334150", ground: "#2C3B2E", edge: "#3B4D3D", cloudA: "#6E7883", cloudB: "#5B6570", dim: 0.5, badge: "#1E221E", badgeInk: "#F2F4F0" },
};
let pal = PALETTE.light;
function applyPalette() {
  pal = dark.matches ? PALETTE.dark : PALETTE.light;
  $("s-ground").setAttribute("fill", pal.ground);
  $("s-edge").setAttribute("fill", pal.edge);
  $("s-cloud-a").setAttribute("fill", pal.cloudA);
  $("s-cloud-b").setAttribute("fill", pal.cloudB);
  badgeBg.setAttribute("fill", pal.badge);
  modeText.setAttribute("fill", "#1A1E1C");
  rangeText.setAttribute("fill", pal.badgeInk);
}
applyPalette();

const mix = (a, b, t) => {
  const pa = a.match(/\w\w/g).map((h) => parseInt(h, 16));
  const pb = b.match(/\w\w/g).map((h) => parseInt(h, 16));
  return "#" + pa.map((v, i) => Math.round(v + (pb[i] - v) * t).toString(16).padStart(2, "0")).join("");
};
const clamp = (x, lo = 0, hi = 1) => Math.max(lo, Math.min(hi, x));
const ease = (x) => (x <= 0 ? 0 : x >= 1 ? 1 : x * x * (3 - 2 * x));
const lerp = (a, b, t) => a + (b - a) * t;

// ---- Boris: one pose at a time, swaying and blinking as in the app (BorisMotion.kt) ----
// Pivots from BorisMotion.borisPivots on main: eye line, pot top and pot centre in the 720 viewport.
const PIVOTS = {
  front: [317, 541, 366], question: [306, 529, 310], explaining: [321, 541, 366], fine: [312, 541, 366],
  thirsty: [318, 541, 366], too_wet: [314, 541, 366], just_watered: [312, 541, 366], cold: [310, 541, 366],
  hot: [310, 541, 366], windy: [312, 541, 366], asleep: [316, 541, 366], brought_in: [312, 541, 366], all_done: [318, 541, 366],
};
let pose = null, swayGroups = [], blinkGroup = null;
function setPose(name) {
  if (name === pose) return;
  pose = name;
  borisEl.innerHTML = POSES[name];
  swayGroups = ["sway_body_0", "sway_body_1", "sway_eyes"].map((id) => borisEl.querySelector(`#${id}`)).filter(Boolean);
  blinkGroup = borisEl.querySelector("#blink");
  moveBoris(performance.now());
}
// SWAY_DEGREES 1.5, SWAY_PERIOD_MS 4000, BLINK_MS 150 to scale 0.1, every 3 to 6 s.
let blinkAt = 3000 + Math.random() * 3000;
function moveBoris(now) {
  const still = reduced.matches;
  const [eyeY, potTop, potCx] = PIVOTS[pose];
  const deg = still ? 0 : 1.5 * Math.sin((2 * Math.PI * now) / 4000);
  for (const g of swayGroups) g.setAttribute("transform", `rotate(${deg.toFixed(3)} ${potCx} ${potTop})`);
  let s = 1;
  if (!still && now >= blinkAt) {
    const p = (now - blinkAt) / 150;
    if (p >= 1) blinkAt = now + 3000 + Math.random() * 3000;
    else s = 1 - 0.9 * (1 - Math.abs(2 * p - 1));
  }
  if (blinkGroup) blinkGroup.setAttribute("transform", s === 1 ? "" : `translate(0 ${eyeY}) scale(1 ${s.toFixed(3)}) translate(0 ${-eyeY})`);
}
let borisVisible = false;
function borisLoop(now) {
  if (!borisVisible || reduced.matches) return;
  moveBoris(now);
  requestAnimationFrame(borisLoop);
}

// ---- timing within a day ----
// t in [0, 1): what happens when. Days with a question or a watering run slower so the hand can be seen.
const ASK_IN = 0.1, ASK_AT = 0.3, ASK_OUT = 0.45;
const waterAt = (d) => (d.answer ? 0.55 : 0.35);
const pourAt = (d) => waterAt(d) + 0.1; // the watering takes effect
const isEvent = (d) => d.answer || d.doseMl;
// When the day's band gives way to the one after its events: the pour, else the answer.
const eventAt = (d) => (d.doseMl ? pourAt(d) : d.answer ? ASK_AT : 0);
const msPerDay = (d) => (d.answer && d.doseMl ? 6200 : d.answer ? 4800 : d.doseMl ? 3200 : d.rain >= 1 ? 1000 : 640);

// Water left (1 = full) through day i for "engine" or "truth": key moments [t, value], a repeated t is a jump.
function keys(i, which) {
  const d = days[i];
  const next = i < LAST ? 1 - days[i + 1][which + "0"] : 1 - d[which];
  const k = [[0, 1 - d[which + "0"]]];
  let cur = k[0][1];
  if (which === "engine" && d.answer) {
    k.push([ASK_AT, cur]);
    cur = 1 - d.engineAnswered;
    k.push([ASK_AT, cur]);
  }
  if (d.doseMl) {
    k.push([pourAt(d), cur]);
    k.push([pourAt(d), 1 - d[which]]);
  }
  k.push([1, next]);
  return k;
}
function waterLeft(i, t, which) {
  const k = keys(i, which);
  for (let j = k.length - 1; j > 0; j--) {
    const [t0, v0] = k[j - 1], [t1, v1] = k[j];
    if (t >= t0) return t1 === t0 ? v1 : lerp(v0, v1, Math.min(1, (t - t0) / (t1 - t0)));
  }
  return k[0][1];
}

// The engine's dry range at time t of day i, from the day it was projected: before the day's answer or watering the
// previous day's still holds. Days in it count from `from`.
function bandAt(i, t) {
  return i > 0 && t < eventAt(days[i]) ? { from: i - 1, d: days[i - 1] } : { from: i, d: days[i] };
}
// The engine's state at the moment: unsure (asking) or sure, from the trace's sd at day start, then after events.
const sureAt = (i, t) => (t < eventAt(days[i]) ? days[i].sure : days[i].sd < trace.confidentSd);

// ---- words ----
const fmt = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", timeZone: "UTC" });
const fmtDay = new Intl.DateTimeFormat("en-GB", { weekday: "short", day: "numeric", month: "short", timeZone: "UTC" });
const fmtLong = new Intl.DateTimeFormat("en-GB", { weekday: "short", day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
const dateOf = (i) => {
  const dt = new Date(days[0].date + "T00:00:00Z");
  dt.setUTCDate(dt.getUTCDate() + i);
  return dt;
};
function span(a, b) {
  const A = dateOf(a), B = dateOf(b);
  if (a === b) return fmt.format(A);
  return `${A.getUTCMonth() === B.getUTCMonth() ? A.getUTCDate() : fmt.format(A)}–${fmt.format(B)}`;
}

// The range in words, as the badge shows it.
function rangeWords(i, t) {
  const { from, d } = bandAt(i, t);
  const [e, , l] = d.range;
  const now = i;
  if (e == null) return "Dry: not within 60 days";
  const a = Math.max(from + e, now);
  if (l == null) return `Could be dry: ${fmt.format(dateOf(a))} or later`;
  const b = from + l;
  if (b < now) return "Could be dry: now";
  return a <= now ? `Could be dry: now to ${fmt.format(dateOf(b))}` : `Could be dry: ${span(a, b)}`;
}

// What the app itself shows for the plant at that moment (Today's card, or the tile's "Check <day>" / next prompt).
function appWords(i, t) {
  const d = days[i];
  if (d.answer && t < ASK_AT) return "App: “How does the soil feel?”";
  if (d.doseMl && t < pourAt(d)) return `App: “Water about ${roundDose(d.doseMl)} ml”`;
  if (d.doseMl && t < pourAt(d) + 0.12) return "App: “Did water run out of the bottom?”";
  const n = t < eventAt(d) && i > 0 ? [days[i - 1].next, i - 1] : [d.next, i];
  const [next, from] = n;
  if (!next) return "App: nothing in the next 10 days";
  const day = from + next[0];
  return `App: ${next[1] === "check" ? "check the soil" : "water"} ${day === i ? "today" : fmtDay.format(dateOf(day))}`;
}

// Learning.kt's answer bands, in depletion: the level each answer stands for.
const BAND = { too_wet: [0, 0.3], ok: [0.3, 0.7], dry: [0.7, 0.95], bone_dry: [0.95, 1] };
// The simulated person feels the soil with a bias and noise (trace meta), as real fingers do, so say when the answer
// and the true level part.
function answerLine(d) {
  const [lo, hi] = BAND[d.answer];
  const off = d.truth0 < lo ? " The soil felt a little drier than it really was." : d.truth0 > hi ? " The soil felt a little wetter than it really was." : "";
  return `“${ANSWER[d.answer]}”: really ${pct(d.truth0)} water left.${off}`;
}

// The rules in play at that moment, by id, and the caption that explains them.
function moment(i, t) {
  const d = days[i];
  const wasSure = i > 0 && days[i - 1].sure;
  if (d.answer && t < ASK_AT) {
    const fade = i > 0 && days.slice(0, i).some((x) => x.sure) && !d.sure;
    return {
      rules: fade ? ["fade", "ask"] : ["ask"],
      text: (fade ? "Its certainty has faded below sure again, so it asks once more. " : "") +
        "The pot could be dry today if the plant drinks faster than the app thinks, so it asks: how does the soil feel 2–3 cm down?",
    };
  }
  if (d.answer && t < (d.doseMl ? pourAt(d) : 1)) {
    const rules = [];
    let text = answerLine(d) + " ";
    if (d.learn === "fits") {
      rules.push("fits");
      text += "That fits what it expected, so it keeps its drinking rate and grows surer: the range narrows.";
    } else if (d.learn === "waits") {
      rules.push("two");
      text += (i < 4
        ? "Drier than it expected, but with under four days of weather here it cannot tell it is spring yet,"
        : "Drier than it expected, but outside spring") +
        " so a drier answer waits for a second one before the rate goes up. It does take the soil as you felt it.";
    } else {
      rules.push("moves");
      if (d.spring) rules.push("spring");
      const faster = d.k > d.k0;
      text += `${faster ? "Drier" : "Wetter"} than it expected, so it now thinks the plant drinks ${faster ? "faster" : "slower"}` +
        `${d.spring ? " (in spring an answer moves the rate at once)" : ""}, and takes the soil as you felt it.`;
    }
    if (d.doseMl) {
      rules.push("water");
      text += d.learn === "fits" && d.answer === "ok"
        ? ` “Damp below” covers up to 70 % used, and its guess of ${Math.round(d.engineAnswered * 100)} % used is past the 60 % watering point: water today, about ${roundDose(d.doseMl)} ml.`
        : ` That is past the watering point: water today, about ${roundDose(d.doseMl)} ml.`;
    } else {
      text += " Not time to water yet.";
    }
    return { rules, text };
  }
  if (d.doseMl && t < pourAt(d)) {
    return { rules: ["sure", "water"], text: `Sure enough of this plant not to ask: the pot should be at the watering point, so it just says water today, about ${roundDose(d.doseMl)} ml.` };
  }
  if (d.doseMl && t < pourAt(d) + 0.3) {
    return {
      rules: ["ranout"],
      text: d.ranOut
        ? "Watered. “Did water run out of the bottom?” Yes, so the app counts the pot as full and starts the count to the next dry day."
        : "Watered. “Did water run out of the bottom?” No, so the app counts the pot as only partly refilled (20 % used), not full.",
    };
  }
  if (i === 0) return { rules: ["use", "dry"], text: "A new plant: an 8-litre pot on a Belgrade balcony, partly sheltered from rain. The app has never seen it drink, so its range for when the pot could be dry is wide." };
  if (d.rain >= 2) return { rules: ["rain"], text: `${Math.round(d.rain)} mm of rain. The app counts half of what falls on the pot’s top, as it is partly sheltered: ${Math.round(d.rainMl)} ml.` };
  if (d.rain >= 0.1) return { rules: ["rain"], text: "A little rain, under 2 mm: the app counts none of it." };
  if (d.sure && !wasSure && i > 0) return { rules: ["sure"], text: "It is now sure of how fast this plant drinks. It stops asking and just says when to water." };
  if (d.tmax >= HEAT_C) return { rules: ["use"], text: `${Math.round(d.tmax)} °C: a hot day. More sun and warmer, drier air mean more water used, and the app reads that from the day’s weather.` };
  return {
    rules: ["use"],
    text: d.sure
      ? "Each day the app takes the plant’s use out of its estimate, from the day’s weather and the rate it has learned."
      : "Each day the app takes the plant’s use out of its estimate, from the day’s weather. It does not know this plant’s drinking rate yet, so its range is wide.",
  };
}

// Boris's pose at that moment (the app's poses; mapping in the comments).
function poseAt(i, t, isNight) {
  const d = days[i];
  if (d.answer && t >= ASK_IN && t < ASK_OUT + 0.06) return "question"; // asked
  if (d.doseMl && t >= pourAt(d) && t < pourAt(d) + 0.3) return "just_watered";
  if (d.answer && t >= ASK_OUT + 0.06 && t < (d.doseMl ? waterAt(d) : 0.8)) return "explaining"; // explaining a rule
  if (isNight) return "asleep";
  const truthNow = 1 - waterLeft(i, t, "truth");
  if ((d.doseMl && t < pourAt(d)) || truthNow >= DRY) return "thirsty"; // water due, or really past the watering point
  if (d.tmax >= HEAT_C) return "hot";
  if (d.rain >= 1) return truthNow < 0.05 ? "too_wet" : "fine"; // rain: over-wet only if the pot is really full
  return sureAt(i, t) ? "fine" : "front"; // sure and nothing due: fine
}

// ---- drawing the scene ----
function drawScene(i, t) {
  const d = days[i];
  // Day and night from the real day length at Belgrade on this date; a question or watering stretches the daylight.
  const half = isEvent(d) ? 0.44 : d.dayHours / 48;
  const sunP = (t - (0.5 - half)) / (2 * half);
  const up = sunP > 0 && sunP < 1;
  const light = up ? clamp(Math.min(sunP, 1 - sunP) * 10) : 0;
  sky.setAttribute("fill", mix(pal.night, d.rain >= 1 ? pal.wetDay : pal.day, light));
  moonCut.setAttribute("fill", mix(pal.night, pal.day, light));
  night.setAttribute("opacity", ((1 - light) * pal.dim).toFixed(3));
  stars.setAttribute("opacity", (1 - light).toFixed(3));
  const arc = (p) => [40 + 560 * p, 250 - 200 * Math.sin(Math.PI * clamp(p))];
  const [sx, sy] = arc(sunP);
  sun.setAttribute("transform", `translate(${sx} ${sy})`);
  sun.setAttribute("opacity", up ? (d.rain >= 1 ? 0.55 : 1) : 0);
  sun.setAttribute("r", d.tmax >= HEAT_C ? 28 : 22);
  const sunset = 0.5 + half, nightLen = 1 - 2 * half;
  const moonP = up ? -1 : (t >= sunset ? t - sunset : t + 1 - sunset) / nightLen;
  const [mx, my] = arc(moonP);
  moon.setAttribute("transform", `translate(${mx} ${my})`);
  moon.setAttribute("opacity", up ? 0 : 1);

  const wet = d.rain >= 1;
  cloud.setAttribute("opacity", wet ? 1 : 0);
  cloud.setAttribute("transform", `translate(${lerp(660, -220, t)} 30)`);
  const streaks = wet ? Math.min(RAIN_DROPS.length, Math.round(4 + d.rain)) : 0;
  rainLines.forEach((l, k) => {
    const [x, y0] = RAIN_DROPS[k];
    l.setAttribute("transform", `translate(${x} ${70 + ((y0 + t * 900) % 150)})`);
    l.setAttribute("opacity", k < streaks ? 1 : 0);
  });

  if (d.answer) {
    const inP = ease((t - ASK_IN) / 0.14), outP = ease((t - ASK_OUT) / 0.14);
    hand.setAttribute("transform", `translate(${lerp(300, 352, inP)} ${lerp(-130, 252, inP) - 380 * outP})`);
    hand.setAttribute("opacity", 1);
    bubble.setAttribute("opacity", t > ASK_AT && t < ASK_OUT + 0.06 ? 1 : 0);
    bubble.setAttribute("transform", "translate(20 88)");
    const [a, b] = ANSWER[d.answer].split(", ");
    ans1.textContent = `“${a}${b ? "," : "”"}`;
    ans2.textContent = b ? `${b}”` : "";
  } else {
    hand.setAttribute("opacity", 0);
    bubble.setAttribute("opacity", 0);
  }

  if (d.doseMl) {
    const p = (t - waterAt(d)) / 0.25;
    const tilt = ease(clamp(p * 3)) * 28 * (1 - ease(clamp((p - 0.85) * 6)));
    can.setAttribute("opacity", p > -0.25 && p < 1.25 ? 1 : 0);
    can.setAttribute("transform", `translate(${lerp(560, 430, ease(clamp(p * 4 + 1)))} 168) rotate(${-tilt})`);
    pourDrops.forEach((c, k) => {
      const f = (t * 40 + k / pourDrops.length) % 1;
      c.setAttribute("cx", -42 - f * 10);
      c.setAttribute("cy", -22 + f * 70);
      c.setAttribute("opacity", p > 0.15 && p < 0.9 ? 1 : 0);
    });
  } else {
    can.setAttribute("opacity", 0);
  }

  // The badge: asking or sure, and the dry range.
  const sure = sureAt(i, t);
  modeBg.setAttribute("fill", sure ? "#9FCB9F" : "#F2B632");
  modeText.textContent = sure ? "Sure" : "Asking";
  rangeText.textContent = rangeWords(i, t);
  badgeBg.setAttribute("width", Math.max(200, rangeText.getComputedTextLength?.() + 22 || 200));
  badge.setAttribute("opacity", 1);

  setPose(poseAt(i, t, light === 0));
  guessBar.style.setProperty("--v", waterLeft(i, t, "engine").toFixed(3));
  realBar.style.setProperty("--v", waterLeft(i, t, "truth").toFixed(3));
}

// ---- the chart ----
function el(tag, attrs, parent) {
  const e = document.createElementNS(NS, tag);
  for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  parent.appendChild(e);
  return e;
}

// Whether day j was inside the dry range as it stood that morning.
function inRangeMorning(j) {
  if (j === 0) return days[0].range[0] === 0;
  const [e, , l] = days[j - 1].range;
  return e != null && j - 1 + e <= j && (l == null || j <= j - 1 + l);
}

function drawChart(i, t) {
  const W = Math.max(280, chart.clientWidth || 640);
  const small = W < 520;
  const H = small ? 210 : 230;
  chart.setAttribute("viewBox", `0 0 ${W} ${H}`);
  chart.replaceChildren();
  const L = 6, R = 6, B = 24;
  const MODE_Y = 4, LANE_Y = 16, LANE_H = 16, T = 44;
  const spanDays = days.length + 10;
  const x = (day) => L + ((W - L - R) * day) / spanDays;
  const y = (v) => T + (H - T - B) * (1 - v);
  const now = i + t;
  const px = (W - L - R) / spanDays;

  // Mode strip: asking (marigold) or sure (moss), day by day so far.
  for (let j = 0; j <= i; j++) {
    const end = j < i ? j + 1 : now;
    const cut = j + eventAt(days[j]);
    const parts = [[j, Math.min(end, cut), days[j].sure], [cut, end, days[j].sd < trace.confidentSd]];
    for (const [a, b, s] of parts) if (b > a) el("rect", { x: x(a), y: MODE_Y, width: Math.max(0.5, x(b) - x(a) + 0.3), height: 7, class: s ? "c-sure" : "c-asking" }, chart);
  }
  // Range lane: days that were inside that morning's dry range, then each ask and watering on top.
  el("rect", { x: L, y: LANE_Y, width: W - L - R, height: LANE_H, rx: 4, class: "c-bg" }, chart);
  for (let j = 0; j <= i; j++) {
    if (!inRangeMorning(j)) continue;
    const b = j < i ? j + 1 : now;
    el("rect", { x: x(j), y: LANE_Y, width: Math.max(0.5, x(b) - x(j) + 0.3), height: LANE_H, class: "c-inrange" }, chart);
  }
  const r = Math.max(2.5, Math.min(5, px * 0.55));
  for (let j = 0; j <= i; j++) {
    const e = days[j];
    if (e.answer && !(j === i && t < ASK_AT)) el("circle", { cx: x(j + ASK_AT), cy: LANE_Y + LANE_H / 2, r, class: `c-ask a-${e.answer}` }, chart);
    if (e.doseMl && !(j === i && t < pourAt(e))) {
      const cx = x(j + pourAt(e)) + (e.answer ? r : 0);
      el("path", { d: `M${cx} ${LANE_Y + 2}l-${r * 0.9} ${r * 1.2}a${r} ${r} 0 1 0 ${r * 1.8} 0Z`, class: "c-water" }, chart);
    }
  }

  // The plot.
  el("rect", { x: L, y: T, width: W - L - R, height: H - T - B, rx: 8, class: "c-bg" }, chart);
  const clipId = "eng-future";
  const defs = el("defs", {}, chart);
  el("rect", { x: x(now), y: 0, width: Math.max(0, W - x(now)), height: H }, el("clipPath", { id: clipId }, defs));

  // The engine's projection from now: its guess (dashed) and the spread between "drinks slower" and
  // "could be dry" (d x e^sd, the engine's own ask test), with the dry range where that spread meets the dry line.
  const { from, d: bd } = bandAt(i, t);
  const fan = el("g", { "clip-path": `url(#${clipId})` }, chart);
  const pts = (arr) => arr.map((v, k) => [x(from + k), y(1 - v)]);
  const up = pts(bd.slow), lo = pts(bd.fast);
  if (up.length > 1) {
    el("path", { d: "M" + up.concat(lo.reverse()).map((p) => p.map((n) => n.toFixed(1)).join(" ")).join("L") + "Z", class: "c-fan" }, fan);
    el("path", { d: "M" + pts(bd.mid).map((p) => p.map((n) => n.toFixed(1)).join(" ")).join("L"), class: "c-proj" }, fan);
  }
  const [e, m, l] = bd.range;
  if (e != null) {
    const a = Math.max(from + e, i), b = l == null ? spanDays : Math.max(from + l + 1, i + 1);
    el("rect", { x: x(a), y: T, width: Math.max(3, x(b) - x(a)), height: H - T - B, class: "c-window" }, chart);
    el("rect", { x: x(a), y: y(1 - DRY) - 5, width: Math.max(3, x(b) - x(a)), height: 10, rx: 5, class: "c-range" }, chart);
    if (m != null && from + m >= i) el("line", { x1: x(from + m), x2: x(from + m), y1: y(1 - DRY) - 9, y2: y(1 - DRY) + 9, class: "c-likely" }, chart);
  }
  el("line", { x1: L, x2: W - R, y1: y(1 - DRY), y2: y(1 - DRY), class: "c-dry" }, chart);

  for (let k = 0; k <= spanDays; k++) {
    const dt = dateOf(k);
    if (dt.getUTCDate() !== 1) continue;
    el("line", { x1: x(k), x2: x(k), y1: H - B, y2: H - B + 5, class: "c-tick" }, chart);
    el("text", { x: x(k) + 3, y: H - 6, class: "c-label" }, chart).textContent = dt.toLocaleString("en-GB", { month: "short", timeZone: "UTC" });
  }

  const path = (which) => {
    const out = [];
    for (let j = 0; j <= i; j++) {
      const end = j < i ? 1 : t;
      for (const [kt, v] of keys(j, which)) if (kt <= end) out.push([j + kt, v]);
      if (j === i) out.push([j + t, waterLeft(j, t, which)]);
    }
    return "M" + out.map(([a, b]) => `${x(a).toFixed(1)} ${y(b).toFixed(1)}`).join("L");
  };
  el("path", { d: path("truth"), class: "c-real" }, chart);
  el("path", { d: path("engine"), class: "c-guess" }, chart);
  el("line", { x1: x(now), x2: x(now), y1: LANE_Y - 2, y2: H - B, class: "c-now" }, chart);
}

// ---- rules ----
const ruleEls = [...rulesEl.querySelectorAll("li[data-rule]")];
function showRules(ids) {
  for (const li of ruleEls) li.classList.toggle("on", ids.includes(li.dataset.rule));
}

function dateHtml(i, t) {
  const d = days[i];
  const weather = `${Math.round(d.tmax)}°, ${d.rain >= 0.1 ? (d.rain < 2 ? "a little rain" : `rain ${Math.round(d.rain)} mm`) : "dry"}`;
  const sure = sureAt(i, t);
  return `<b>${fmtLong.format(dateOf(i))}</b><span>${weather}</span><span class="eng-mode ${sure ? "sure" : "asking"}">${sure ? "Sure" : "Asking"}</span><span class="eng-window">${rangeWords(i, t)}</span><span class="eng-app">${appWords(i, t)}</span>`;
}

// Reserve the height of the tallest date line plus caption at the current width, so changing text never moves the page.
const readEl = captionEl.parentElement;
function reserveRead() {
  const probe = readEl.cloneNode(true);
  probe.removeAttribute("id");
  probe.style.cssText = `position:absolute;visibility:hidden;pointer-events:none;min-height:0;width:${readEl.clientWidth}px`;
  probe.querySelectorAll("[id]").forEach((n) => n.removeAttribute("id"));
  const [pd, pc] = probe.children;
  readEl.after(probe);
  let max = 0;
  const seen = new Set();
  for (let i = 0; i <= LAST; i++) {
    for (const t of [0, 0.3, 0.6, 0.99]) {
      const html = dateHtml(i, t), text = moment(i, t).text;
      if (seen.has(html + text)) continue;
      seen.add(html + text);
      pd.innerHTML = html;
      pc.textContent = text;
      max = Math.max(max, probe.offsetHeight);
    }
  }
  probe.remove();
  readEl.style.minHeight = `${max}px`;
}

let shownCaption = "";
let captionSince = 0;
function render(pos, now = 0) {
  const i = Math.min(LAST, Math.floor(pos));
  const t = pos >= LAST + 1 ? 0.999 : pos - i;
  const d = days[i];
  drawScene(i, t);
  drawChart(i, t);
  dateEl.innerHTML = dateHtml(i, t);
  // Keep a quiet-day caption up long enough to read; a question or a watering replaces it at once.
  const mo = moment(i, t);
  if (mo.text !== shownCaption && (isEvent(d) || i === 0 || !playing || now - captionSince > 2600)) {
    shownCaption = mo.text;
    captionSince = now;
    captionEl.textContent = mo.text;
    showRules(mo.rules);
  }
  scrub.value = i;
}

// ---- playing ----
let pos = 0;
let playing = false;
let last = 0;
let started = false;
let autoPaused = false;

function frame(now) {
  if (!playing) return;
  const dt = Math.min(100, now - last);
  last = now;
  pos += dt / msPerDay(days[Math.min(LAST, Math.floor(pos))]);
  if (pos >= LAST + 1) {
    pos = LAST + 0.999;
    stop();
  }
  render(pos, now);
  if (playing) requestAnimationFrame(frame);
}
function play() {
  if (pos >= LAST + 0.5) pos = 0;
  playing = true;
  started = true;
  playBtn.textContent = "Pause";
  last = performance.now();
  requestAnimationFrame(frame);
}
function stop() {
  playing = false;
  playBtn.textContent = pos >= LAST + 0.5 ? "Play again" : "Play";
}
playBtn.addEventListener("click", () => {
  autoPaused = false;
  if (playing) stop();
  else play();
});
scrub.addEventListener("input", () => {
  stop();
  autoPaused = false;
  started = true;
  // An event day opens on the moment its answer or watering shows; a quiet day at midday.
  const d = days[Number(scrub.value)];
  pos = Number(scrub.value) + (d.answer ? ASK_AT + 0.05 : d.doseMl ? waterAt(d) : 0.5);
  render(pos);
});
window.addEventListener("resize", () => {
  reserveRead();
  render(pos);
});
reserveRead();
document.fonts?.ready.then(reserveRead);
dark.addEventListener("change", () => {
  applyPalette();
  render(pos);
});
// For screenshots and links: #engine?day=<n>&t=<0..1> shows that moment, paused.
const q = new URLSearchParams(location.hash.split("?")[1] || "");

// Watch the scene (fixed aspect), not the figure: the figure's height changes with the text, the scene's does not.
// Any visible pixel plays it; it pauses only once the scene is fully off screen. A pause by the user is never undone here.
new IntersectionObserver((entries) => {
  for (const e of entries) {
    borisVisible = e.isIntersecting;
    if (borisVisible && !reduced.matches) requestAnimationFrame(borisLoop);
    if (reduced.matches || q.has("day")) continue;
    if (e.isIntersecting && (!started || autoPaused)) {
      autoPaused = false;
      play();
    } else if (!e.isIntersecting && playing) {
      stop();
      autoPaused = true;
    }
  }
}, { threshold: 0 }).observe(scene);

if (q.has("day")) {
  pos = Number(q.get("day")) + Number(q.get("t") ?? 0.5);
  render(pos);
} else if (reduced.matches) {
  // No motion unless asked for: the whole summer as a still, with a button to play it.
  pos = LAST + 0.5;
  render(pos);
} else {
  render(pos);
}
