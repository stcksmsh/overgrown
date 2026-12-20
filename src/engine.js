// "One plant, one summer": the engine's own day-by-day trace for one simulated plant, animated.
// The numbers come from src/engine-trace.json, written by tools/engine-trace/Trace.kt; nothing here is invented
// except the drawing (and the plant's growth, which the engine does not model).
import trace from "./engine-trace.json";
import borisSvg from "./boris.svg?raw";

const NS = "http://www.w3.org/2000/svg";
const days = trace.days;
const LAST = days.length - 1;
const DRY = trace.dryFraction;
const CONFIDENT = trace.confidentSd;

const root = document.getElementById("engine");
const scene = document.getElementById("eng-scene");
const chart = document.getElementById("eng-chart");
const dateEl = document.getElementById("eng-date");
const captionEl = document.getElementById("eng-caption");
const playBtn = document.getElementById("eng-play");
const scrub = document.getElementById("eng-day");
const guessBar = document.getElementById("eng-guess");
const realBar = document.getElementById("eng-real");
root.style.setProperty("--dry", 1 - DRY);

const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");

// ---- the scene ----
const STARS = [[60, 40], [140, 90], [250, 30], [330, 70], [470, 45], [560, 95], [610, 30], [400, 110]];
scene.innerHTML = `
  <rect id="s-sky" width="640" height="340"/>
  <g id="s-stars" fill="#fff">${STARS.map(([x, y]) => `<circle cx="${x}" cy="${y}" r="1.8"/>`).join("")}</g>
  <circle id="s-sun" r="22" fill="#F2B632"/>
  <g id="s-moon"><circle r="16" fill="#EEF0EC"/><circle r="14" cx="7" cy="-4" id="s-moon-cut"/></g>
  <g id="s-cloud">
    <g id="s-rain" stroke="#5B8FC4" stroke-width="3" stroke-linecap="round"></g>
    <path fill="#E6EAEE" d="M0 40a22 22 0 0 1 22-22a30 30 0 0 1 56-6a24 24 0 0 1 42 28Z"/>
    <path fill="#D2D8DE" d="M90 70a18 18 0 0 1 18-18a24 24 0 0 1 46-4a20 20 0 0 1 34 22Z"/>
  </g>
  <rect y="292" width="640" height="48" fill="#C9D6BF"/>
  <rect y="292" width="640" height="4" fill="#B3C4A6"/>
  <svg id="s-boris" x="190" y="36" width="260" height="260" viewBox="0 0 720 720">${borisSvg.replace(/<!--.*?-->|<svg[^>]*>|<\/svg>/gs, "")}</svg>
  <g id="s-can" fill="#F2B632">
    <g id="s-pour" fill="#5B8FC4"></g>
    <path d="M0 0h54v38a6 6 0 0 1-6 6h-42a6 6 0 0 1-6-6Z"/>
    <path d="M2 8L-40 -22" stroke="#F2B632" stroke-width="8" stroke-linecap="round"/>
    <path d="M10 0a17 17 0 0 1 34 0" fill="none" stroke="#C9921F" stroke-width="6"/>
  </g>
  <g id="s-hand">
    <rect x="-13" y="-120" width="30" height="70" rx="6" fill="#3C7F45"/>
    <rect x="-16" y="-58" width="36" height="40" rx="14" fill="#D9A37A"/>
    <rect x="-4" y="-30" width="11" height="34" rx="5.5" fill="#D9A37A"/>
  </g>
  <g id="s-bubble">
    <path d="M14 0h152a14 14 0 0 1 14 14v26a14 14 0 0 1-14 14h-90l-18 16v-16h-44a14 14 0 0 1-14-14v-26a14 14 0 0 1 14-14Z" fill="#FFFFFF" stroke="#1A1E1C" stroke-width="2"/>
    <text id="s-answer" x="90" y="36" text-anchor="middle" font-size="22" font-weight="700" fill="#1A1E1C"></text>
  </g>
  <rect id="s-night" width="640" height="340" fill="#0B1424" pointer-events="none"/>`;
const $ = (id) => scene.querySelector(`#${id}`);
const sky = $("s-sky"), stars = $("s-stars"), sun = $("s-sun"), moon = $("s-moon"), moonCut = $("s-moon-cut");
const cloud = $("s-cloud"), rainG = $("s-rain"), can = $("s-can"), pour = $("s-pour"), hand = $("s-hand");
const bubble = $("s-bubble"), answerText = $("s-answer"), night = $("s-night");
const grow = scene.querySelector(".boris-grow");

const RAIN_DROPS = Array.from({ length: 22 }, (_, k) => [10 + ((k * 37) % 170), (k * 53) % 120]);
rainG.innerHTML = RAIN_DROPS.map(() => `<line x1="0" y1="0" x2="-4" y2="12"/>`).join("");
const rainLines = [...rainG.children];
pour.innerHTML = Array.from({ length: 6 }, () => `<circle r="3.5"/>`).join("");
const pourDrops = [...pour.children];

const mix = (a, b, t) => {
  const pa = a.match(/\w\w/g).map((h) => parseInt(h, 16));
  const pb = b.match(/\w\w/g).map((h) => parseInt(h, 16));
  return "#" + pa.map((v, i) => Math.round(v + (pb[i] - v) * t).toString(16).padStart(2, "0")).join("");
};
const clamp = (x, lo = 0, hi = 1) => Math.max(lo, Math.min(hi, x));
const ease = (x) => (x <= 0 ? 0 : x >= 1 ? 1 : x * x * (3 - 2 * x));
const lerp = (a, b, t) => a + (b - a) * t;

// Within one day, t in [0, 1): what happens when. Event days run slower so the hand can be seen.
const isEvent = (d) => d.asked || d.wateredMl;
const ASK_IN = 0.1, ASK_AT = 0.3, ASK_OUT = 0.45;
const waterAt = (d) => (d.asked ? 0.55 : 0.35);
// When the trace's after-event values take over: at the pour if the pot was watered, else at the answer.
const eventAt = (d) => (d.wateredMl ? waterAt(d) + 0.1 : d.asked ? ASK_AT : 0);
const msPerDay = (d) => (d.asked && d.wateredMl ? 5200 : d.asked ? 3800 : d.wateredMl ? 2600 : d.rain >= 1 ? 900 : 620);

// Water left (1 = full) at time t of day i, from the trace: the start of the day, a jump when the person
// answers or waters, then the day's use down to the next morning.
function waterLeft(i, t, which) {
  const d = days[i];
  const before = 1 - d[which + "0"], after = 1 - d[which];
  const next = i < LAST ? 1 - days[i + 1][which + "0"] : after;
  const at = eventAt(d);
  if (t < at) return before;
  return lerp(after, next, at >= 1 ? 1 : (t - at) / (1 - at));
}

function drawScene(i, t) {
  const d = days[i];
  // Day and night from the real day length at Belgrade on this date.
  // A day with a question or a watering is shown slowly, so its daylight is stretched to hold the hand and the can.
  const half = isEvent(d) ? 0.44 : d.dayHours / 48;
  const sunP = (t - (0.5 - half)) / (2 * half); // 0 at sunrise, 1 at sunset
  const up = sunP > 0 && sunP < 1;
  const light = up ? clamp(Math.min(sunP, 1 - sunP) * 10) : 0;
  sky.setAttribute("fill", mix("#22304A", d.rain >= 1 ? "#B9C7D3" : "#CFE3F3", light));
  moonCut.setAttribute("fill", mix("#22304A", "#CFE3F3", light));
  night.setAttribute("opacity", ((1 - light) * 0.38).toFixed(3));
  stars.setAttribute("opacity", (1 - light).toFixed(3));
  const arc = (p) => [40 + 560 * p, 250 - 200 * Math.sin(Math.PI * clamp(p))];
  const [sx, sy] = arc(sunP);
  sun.setAttribute("transform", `translate(${sx} ${sy})`);
  sun.setAttribute("opacity", up ? (d.rain >= 1 ? 0.55 : 1) : 0);
  sun.setAttribute("r", d.tmax >= 30 ? 27 : 22);
  const sunset = 0.5 + half, nightLen = 1 - 2 * half;
  const moonP = up ? -1 : ((t >= sunset ? t - sunset : t + 1 - sunset) / nightLen);
  const [mx, my] = arc(moonP);
  moon.setAttribute("transform", `translate(${mx} ${my})`);
  moon.setAttribute("opacity", up ? 0 : 1);

  // Weather: a cloud drifts through on a day with rain, more streaks for more rain.
  const wet = d.rain >= 1;
  cloud.setAttribute("opacity", wet ? 1 : 0);
  cloud.setAttribute("transform", `translate(${lerp(660, -220, t)} 30)`);
  const streaks = wet ? Math.min(RAIN_DROPS.length, Math.round(4 + d.rain)) : 0;
  rainLines.forEach((l, k) => {
    const [x, y0] = RAIN_DROPS[k];
    const y = 70 + ((y0 + t * 900) % 150);
    l.setAttribute("transform", `translate(${x} ${y})`);
    l.setAttribute("opacity", k < streaks ? 1 : 0);
  });

  // Growth is drawn only: from about four fifths to full size over the summer.
  const s = 0.8 + 0.2 * ((i + t) / days.length);
  grow.setAttribute("transform", `translate(360 575) scale(${s.toFixed(4)}) translate(-360 -575)`);

  // The hand: in, finger to the soil, the answer, out.
  if (d.asked) {
    const inP = ease((t - ASK_IN) / 0.14), outP = ease((t - ASK_OUT) / 0.14);
    const y = lerp(-130, 250, inP) - 380 * outP;
    hand.setAttribute("transform", `translate(${lerp(250, 300, inP)} ${y})`);
    hand.setAttribute("opacity", 1);
    const showing = t > ASK_AT && t < ASK_OUT + 0.06;
    bubble.setAttribute("opacity", showing ? 1 : 0);
    bubble.setAttribute("transform", "translate(40 92)");
    answerText.textContent = d.answer ? `“${d.answer[0].toUpperCase()}${d.answer.slice(1)}”` : "";
  } else {
    hand.setAttribute("opacity", 0);
    bubble.setAttribute("opacity", 0);
  }

  // The watering can.
  if (d.wateredMl) {
    const p = (t - waterAt(d)) / 0.25;
    const vis = p > -0.25 && p < 1.25;
    const tilt = ease(clamp(p * 3)) * 28 * (1 - ease(clamp((p - 0.85) * 6)));
    can.setAttribute("opacity", vis ? 1 : 0);
    can.setAttribute("transform", `translate(${lerp(560, 430, ease(clamp(p * 4 + 1)))} 168) rotate(${-tilt})`);
    pourDrops.forEach((c, k) => {
      const f = ((t * 40 + k / pourDrops.length) % 1);
      c.setAttribute("cx", -42 - f * 10);
      c.setAttribute("cy", -22 + f * 70);
      c.setAttribute("opacity", p > 0.15 && p < 0.9 ? 1 : 0);
    });
  } else {
    can.setAttribute("opacity", 0);
  }

  guessBar.style.setProperty("--v", waterLeft(i, t, "engine").toFixed(3));
  realBar.style.setProperty("--v", waterLeft(i, t, "truth").toFixed(3));
}

// ---- the chart ----
const fmt = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", timeZone: "UTC" });
const fmtLong = new Intl.DateTimeFormat("en-GB", { weekday: "short", day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
const dateOf = (i, plus = 0) => {
  const dt = new Date(days[0].date + "T00:00:00Z");
  dt.setUTCDate(dt.getUTCDate() + i + plus);
  return dt;
};

function el(tag, attrs, parent) {
  const e = document.createElementNS(NS, tag);
  for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  parent.appendChild(e);
  return e;
}

function drawChart(i, t) {
  const W = Math.max(280, chart.clientWidth || 640);
  const H = W < 520 ? 150 : 170;
  chart.setAttribute("viewBox", `0 0 ${W} ${H}`);
  chart.replaceChildren();
  const L = 6, R = 6, T = 38, B = 24;
  const span = days.length + 12;
  const x = (day) => L + ((W - L - R) * day) / span;
  const y = (v) => T + (H - T - B) * (1 - v);

  el("rect", { x: L, y: T, width: W - L - R, height: H - T - B, rx: 8, class: "c-bg" }, chart);
  // When the app expects the pot to be dry: earliest to latest day for its current guess of the plant.
  const [from, [early, likely, late]] = rangeAt(i, t);
  if (early != null) {
    const x0 = x(from + early), x1 = x(Math.min(span, from + (late ?? span)));
    el("rect", { x: x0, y: T, width: Math.max(3, x1 - x0), height: H - T - B, class: "c-window" }, chart);
    if (likely != null) el("line", { x1: x(from + likely), x2: x(from + likely), y1: T, y2: H - B, class: "c-likely" }, chart);
  }
  el("line", { x1: L, x2: W - R, y1: y(1 - DRY), y2: y(1 - DRY), class: "c-dry" }, chart);

  // Month ticks.
  for (let k = 0; k <= span; k++) {
    const dt = dateOf(k);
    if (dt.getUTCDate() !== 1) continue;
    el("line", { x1: x(k), x2: x(k), y1: H - B, y2: H - B + 5, class: "c-tick" }, chart);
    el("text", { x: x(k) + 3, y: H - 6, class: "c-label" }, chart).textContent = dt.toLocaleString("en-GB", { month: "short", timeZone: "UTC" });
  }

  // The two lines up to now.
  const path = (which) => {
    const pts = [];
    for (let j = 0; j <= i; j++) {
      const at = eventAt(days[j]);
      const end = j < i ? 1 : t;
      pts.push([j, waterLeft(j, 0, which)]);
      if (end > at && at > 0) pts.push([j + at, waterLeft(j, at, which)]);
      pts.push([j + end, waterLeft(j, end, which)]);
    }
    return "M" + pts.map(([a, b]) => `${x(a).toFixed(1)} ${y(b).toFixed(1)}`).join("L");
  };
  el("path", { d: path("truth"), class: "c-real" }, chart);
  el("path", { d: path("engine"), class: "c-guess" }, chart);

  // Questions and waterings so far, each on its own row. Markers closer than they are wide merge into one,
  // which on a phone joins questions a few days apart.
  let lastAsk = -99, lastWater = -99;
  for (let j = 0; j <= i; j++) {
    const e = days[j];
    if (e.asked && !(j === i && t < ASK_AT) && x(j + ASK_AT) - lastAsk >= 10) {
      lastAsk = x(j + ASK_AT);
      el("circle", { cx: lastAsk, cy: T - 26, r: 5, class: "c-ask" }, chart);
    }
    if (e.wateredMl && !(j === i && t < eventAt(e)) && x(j + eventAt(e)) - lastWater >= 10) {
      lastWater = x(j + eventAt(e));
      el("path", { d: `M${lastWater} ${T - 4}l-4.5 -6a5.6 5.6 0 1 0 9 0Z`, class: "c-water" }, chart);
    }
  }
  el("line", { x1: x(i + t), x2: x(i + t), y1: T - 4, y2: H - B, class: "c-now" }, chart);
}

// The dry range shown at time t of day i: the trace's range is after the day's answer or watering, so before that
// moment the previous day's still holds. Returns the day it counts from and the range.
function rangeAt(i, t) {
  return i > 0 && t < eventAt(days[i]) ? [i - 1, days[i - 1].range] : [i, days[i].range];
}

// ---- words ----
// After a watering the range is for the refilled pot, so it is labelled as the next one.
function windowText(i0, t) {
  const [i, [early, , late]] = rangeAt(i0, t);
  const label = days[i0].wateredMl && t >= eventAt(days[i0]) ? "Next dry:" : "Dry:";
  if (early == null) return `${label} not for weeks`;
  if (late != null && i + late <= i0) return "Dry: today";
  const a = dateOf(i, early);
  if (early === late) return `${label} ${fmt.format(a)}`;
  if (late == null) return `${label} ${fmt.format(a)} or later`;
  const b = dateOf(i, late);
  const from = a.getUTCMonth() === b.getUTCMonth() ? a.getUTCDate() : fmt.format(a);
  return `${label} ${from}–${fmt.format(b)}`;
}

const firstConfident = days.findIndex((d) => d.sd < CONFIDENT);
const round50 = (ml) => Math.max(50, Math.round(ml / 50) * 50);

// What the answer did to the app's belief about how fast this plant drinks (its K, in the trace).
function learned(i) {
  const before = i > 0 ? days[i - 1].k : 1, after = days[i].k;
  if (after < before * 0.97) return "So the plant drinks more slowly than the app thought: the guess moves later and narrows.";
  if (after > before * 1.03) return "So the plant drinks faster than the app thought: the guess moves earlier and narrows.";
  return "That fits what the app expected, so it grows surer: the guess narrows.";
}

function caption(i, t) {
  const d = days[i];
  if (d.asked && t < ASK_AT) return "It isn’t sure yet whether the pot is dry, so it asks: how does the soil feel a finger deep?";
  if (d.asked && (d.answer === "moist" || d.answer === "wet")) return `“${d.answer === "wet" ? "Wet" : "Still moist"}.” ${learned(i)} Not time to water yet.`;
  if (d.asked && d.wateredMl && t < waterAt(d)) return `“${d.answer === "bone dry" ? "Bone dry" : "Dry"}.” Time to water. ${learned(i)}`;
  if (d.wateredMl && t < eventAt(d) && i >= firstConfident && !d.asked)
    return `It is sure enough of this plant now not to ask. It just says: water today, about ${round50(d.wateredMl)} ml.`;
  if (d.wateredMl) return `Watered, about ${round50(d.wateredMl)} ml. The pot is full again, and the countdown to the next dry day starts over.`;
  if (i === 0) return "A new plant in an 8-litre pot on a Belgrade balcony. The app has never seen it drink, so its guess of when the pot will be dry is wide.";
  if (i >= firstConfident && i < firstConfident + 4) return "After a few answers it is sure enough of this plant to stop asking. From here on it just says when to water.";
  if (d.rain >= 5) return `${Math.round(d.rain)} mm of rain. Some of it lands in the pot, and the app counts it from the weather record.`;
  if (d.rain >= 1) return "A little rain. Most of it misses the pot under the balcony.";
  if (d.et0 >= 5.5) return "A hot, dry day. Sun and warm air pull water out of the pot faster, and the app reads that from the weather.";
  return i < firstConfident
    ? "Each day the sun and air draw water out of the pot. The app works out how much from the weather, but it doesn’t yet know how thirsty this plant is."
    : "Each day the sun and air draw water out of the pot. The app works it out from the weather and what it has learned about this plant.";
}

let shownCaption = "";
let captionSince = 0;
function render(pos, now = 0) {
  const i = Math.min(LAST, Math.floor(pos));
  const t = pos >= LAST + 1 ? 0.999 : pos - i;
  drawScene(i, t);
  drawChart(i, t);
  const d = days[i];
  const weather = d.rain >= 1 ? `${Math.round(d.tmax)}°, ${d.rain < 2 ? "a little rain" : `rain ${Math.round(d.rain)} mm`}` : `${Math.round(d.tmax)}°, dry`;
  dateEl.innerHTML = `<b>${fmtLong.format(dateOf(i))}</b><span>${weather}</span><span class="eng-window">${windowText(i, t)}</span>`;
  // Keep a quiet-day caption up long enough to read; a question or a watering replaces it at once.
  const c = caption(i, t);
  if (c !== shownCaption && (isEvent(d) || i === 0 || !playing || now - captionSince > 2600)) {
    shownCaption = c;
    captionSince = now;
    captionEl.textContent = c;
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
  const i = Math.min(LAST, Math.floor(pos));
  pos += dt / msPerDay(days[i]);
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
  pos = Number(scrub.value) + 0.35;
  render(pos);
});
window.addEventListener("resize", () => render(pos));

if (reduced.matches) {
  // No motion unless asked for: the whole summer as a still, with a button to play it.
  pos = LAST + 0.8;
  render(pos);
  playBtn.textContent = "Play";
} else {
  render(pos);
  new IntersectionObserver((entries) => {
    for (const e of entries) {
      if (e.isIntersecting && (!started || autoPaused)) {
        autoPaused = false;
        play();
      } else if (!e.isIntersecting && playing) {
        stop();
        autoPaused = true;
      }
    }
  }, { threshold: 0.35 }).observe(root);
}
