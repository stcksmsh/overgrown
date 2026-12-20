// Checks src/engine-trace.json against the engine's rules before the animation shows it.
// Run: node tools/engine-trace/validate.mjs [trace.json]. Exits 1 and lists each failure.
// Rules and their sources: Engine.kt (main) recommend/apply, Learning.kt bands, WaterBalance.kt dose and rain.
import { readFileSync } from "node:fs";

const file = process.argv[2] ?? new URL("../../src/engine-trace.json", import.meta.url);
const t = JSON.parse(readFileSync(file, "utf8"));
const days = t.days;
const DRY = t.dryFraction;
const SURE = t.confidentSd;
const BAND = { too_wet: [0, 0.3], ok: [0.3, 0.7], dry: [0.7, 0.95], bone_dry: [0.95, 1] };
const bad = [];
const fail = (i, msg) => bad.push(`day ${i} (${days[i]?.date}): ${msg}`);
const near = (a, b, eps = 0.0015) => Math.abs(a - b) <= eps;

const FIELDS = ["date", "tmax", "tmin", "rain", "et0", "engine0", "engine", "truth0", "truth", "sd0", "sd", "sure", "range", "next", "rainMl"];
days.forEach((d, i) => {
  const missing = FIELDS.filter((k) => !(k in d));
  if (missing.length) return fail(i, `missing ${missing.join(", ")}`);
  if (d.answer && !BAND[d.answer]) return fail(i, `answer "${d.answer}" is not one of the app's four`);
  // Weather plausible for Belgrade, May to August.
  if (d.tmax < 8 || d.tmax > 42 || d.tmin < 0 || d.tmin > 30 || d.tmin > d.tmax) fail(i, `temperatures ${d.tmin}..${d.tmax}`);
  if (d.rain < 0 || d.rain > 120) fail(i, `rain ${d.rain} mm`);
  if (d.et0 < 0.3 || d.et0 > 9) fail(i, `ET0 ${d.et0} mm`);
  // Rain the engine counts: none under 2 mm, else rain x pot top x 0.5 (partly sheltered).
  if (d.rain < 2 && d.rainMl > 0) fail(i, `counted ${d.rainMl} ml from ${d.rain} mm`);
  if (d.rain >= 2 && !(d.rainMl > 0)) fail(i, `${d.rain} mm counted as nothing`);

  // Levels on one scale: depletion 0 (full) to 1 (empty).
  for (const k of ["engine0", "engine", "truth0", "truth"]) if (!(d[k] >= 0 && d[k] <= 1)) fail(i, `${k} = ${d[k]}`);

  // Within the day the engine's level moves only for an answer or a watering.
  const event = d.answer || d.doseMl;
  if (!event && !near(d.engine, d.engine0)) fail(i, `engine level jumped ${d.engine0} -> ${d.engine} with no event`);
  if (!event && !near(d.truth, d.truth0)) fail(i, `true level jumped ${d.truth0} -> ${d.truth} with no event`);

  // Overnight: up by the day's use, down only when rain was counted.
  if (i < days.length - 1) {
    const step = days[i + 1].engine0 - d.engine;
    if (step < -0.002 && !(d.rainMl > 0)) fail(i, `engine level rose ${-step.toFixed(3)} overnight with no rain counted`);
    if (step > 0.35) fail(i, `engine used ${step.toFixed(3)} of the pot in a day`);
    const tstep = days[i + 1].truth0 - d.truth;
    if (tstep < -0.002 && !(d.rain > 0)) fail(i, `true level rose overnight with no rain`);
    if (days[i + 1].engine0 < 0.02 && d.engine > 0.1 && !(d.rainMl > 0)) fail(i, `refilled to full overnight with no rain`);
  }

  // Asks: only when unsure and the pot could be dry, d x exp(sd) >= dry fraction (Engine.kt askDue, D130).
  if (d.answer) {
    if (d.sure) fail(i, `asked while sure (sd0 ${d.sd0})`);
    if (d.engine0 * Math.exp(d.sd0) < DRY - 0.002) fail(i, `asked at ${d.engine0} with sd ${d.sd0}: d x e^sd below ${DRY}`);
    // The answer must be one an honest person with this person's bias and noise could give.
    const [lo, hi] = BAND[d.answer];
    const p = d.truth0 + t.personBias;
    const gap = p < lo ? lo - p : p > hi ? p - hi : 0;
    if (gap > 3 * t.personNoiseSd) fail(i, `answer ${d.answer} with the pot really at ${d.truth0} (more than 3 sd of the person's noise)`);
    // After an answer the engine holds the level the answer says (Learning.update coerces into the band).
    if (!(d.engineAnswered >= lo - 0.002 && d.engineAnswered <= hi + 0.002) && d.learn !== "fits") fail(i, `engine level after the answer ${d.engineAnswered} is outside ${d.answer}`);
  } else if (!d.sure && d.engine0 * Math.exp(d.sd0) >= DRY + 0.002 && !d.hold) {
    fail(i, `missed ask: d ${d.engine0} x e^${d.sd0} reaches ${DRY}`);
  }

  // Waterings: after a dry answer, or when sure and the pot reached the dry fraction (Engine.kt, D142).
  if (d.doseMl) {
    const afterAnswer = d.answer ? d.engineAnswered : d.engine0;
    if (afterAnswer < DRY - 0.002) fail(i, `watered at ${afterAnswer}, under the dry fraction`);
    if (!d.answer && !d.sure) fail(i, `water without a question while unsure`);
    const dose = afterAnswer * t.capacityMl * 1.15; // WaterBalance.doseMl, drained pot
    if (Math.abs(dose - d.doseMl) > 2) fail(i, `dose ${d.doseMl} ml, expected ${dose.toFixed(0)}`);
    if (d.doseMl < 100 || d.doseMl > t.capacityMl * 1.15) fail(i, `dose ${d.doseMl} ml implausible for an 8 L pot`);
    if (d.ranOut && d.engine !== 0) fail(i, `ran out of the bottom but the engine level is ${d.engine}, not full`);
    if (d.ranOut === false && !near(d.engine, Math.min(afterAnswer, 0.2))) fail(i, `partial watering left ${d.engine}`);
  } else if (d.sure && d.engine0 >= DRY && !d.hold) {
    fail(i, `missed watering: sure and the level is ${d.engine0}`);
  }

  // The band: earliest day = the first day the engine would ask (fast curve), likely, latest; in order.
  const [e, m, l] = d.range;
  if (e != null && m != null && e > m) fail(i, `band earliest ${e} after likely ${m}`);
  if (m != null && l != null && m > l) fail(i, `band likely ${m} after latest ${l}`);
  // An ask falls inside yesterday's band, on its first day unless the band had already begun (the band's earliest
  // edge is the engine's own ask test, so an answer that fits can leave it open and the next day asks again).
  if (d.answer && i > 0) {
    const y = days[i - 1];
    if (y.range[0] == null || y.range[0] > 1) fail(i, `ask is before the band shown the day before (earliest was +${y.range[0]})`);
    if (!y.next || y.next[0] !== 1 || y.next[1] !== "check") fail(i, `the app's next prompt the day before was ${JSON.stringify(y.next)}, not a check today`);
  }
  if (d.doseMl && !d.answer && i > 0 && !(days[i - 1].next?.[0] === 1 && days[i - 1].next?.[1] === "water")) fail(i, `water day not announced the day before`);
});

if (bad.length) {
  console.error(`${bad.length} problem(s) in ${file}:\n` + bad.join("\n"));
  process.exit(1);
}
const asks = days.filter((d) => d.answer).length;
const waters = days.filter((d) => d.doseMl).length;
console.log(`ok: ${days.length} days, ${asks} asks, ${waters} waterings, ${days.filter((d) => d.hold).length} holds`);
