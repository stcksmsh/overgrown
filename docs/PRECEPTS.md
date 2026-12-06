# UI precepts

## Invariants (never traded)

- I1 Text and its fill meet 4.5:1; gauge, chip, border and selection graphics meet 3:1, in both themes, unless the same information is in text beside it or the control is disabled. [D32] [D62]
- I2 Every screen works at 2.0x font scale in a 360 dp window (the narrowest supported width [owner]): no clipped, ellipsised, overlapping or mid-word-broken text. [DESIGN 3 says 1.3x; D62 raises it to 2.0x]
- I3 A one-word plant name of 12 letters is never cut. [DESIGN 3] [D62]
- I4 Every clickable thing is at least 48 x 48 dp, text links included; only Material's TimePicker AM/PM toggle is excepted. [DESIGN 4] [D62]
- I5 Colour is never the only signal: every state also has words and an icon or glyph; a selection on a surface also carries a check mark. [DESIGN 1.4] [D62]
- I6 TalkBack: every tappable node has words; state is announced in words; one-of-several choices read as radio buttons. [DESIGN 8] [D46]
- I7 The person never sees model words: "water balance", "estimate", "K", "depletion", "confidence". [DESIGN 1.3]
- I8 Toxicity is never shown as "safe"; unknown and no-known-toxicity look different; the disclaimer always follows. [BRIEF 2.10] [BRIEF 6.5] [D59]
- I9 The Boris voice never changes the action, dose, plant name, time, warning or a notification title, adds no care fact, and is absent from toxicity, safety, data loss, permissions, privacy and legal text. [D52]
- I10 A destructive action is brick and sits behind a confirmation or is followed by Undo. [DESIGN 5] [D43]
- I11 Fonts and glyphs are bundled; none are downloaded at runtime. [DESIGN 3] [DESIGN 8]

## Priorities (ranked; the higher one wins a conflict)

P1–P3 follow DESIGN section 1 order; P4–P6 rank below them in the order shown. [owner]

- P1 A quiet screen (colour only where the person is needed) over brand colour on every plant. [DESIGN 1.1] [DESIGN 9.8]
- P2 Answering on the card that asks over a separate check-in screen. [DESIGN 1.2]
- P3 Plain, approximate words over the model's exact numbers. [DESIGN 1.3] [DESIGN 7]
- P4 Whole words at large font over the fixed type sizes and row layouts. [D62]
- P5 A short add-plant flow over exposing every input; precise fields go under "Advanced". [BRIEF 8] [DESIGN 6]
- P6 One alert card per weather event over one card per day or per plant. [DESIGN 5] [D35]

## Anti-goals (what this UI deliberately does not try to be)

- Not a model readout: no coordinates or litres unless "Advanced" is opened. [DESIGN 6]
- Not themed by wallpaper: no dynamic colour. [DESIGN 1.5]
- Not decorated: no shadows, gradients, or borders on state blocks. [DESIGN 4]
- Not chatty: short sentences, sentence case, no exclamation marks, no emoji. [DESIGN 7]
- No intro carousel: the empty Today and the wizard are the onboarding. [D60]
- No accounts, sync, social, AI chat, ads, analytics, donations UI or widgets. [BRIEF 1]
- Not louder than the data: a toxicity caution is semibold, never in the error colour. [D59]

## Worked conflicts

- P4 vs type sizes at 2.0x: display titles shrink in 10 % steps, to no less than half, only until no word breaks; button rows drop columns or move under the text. [D62]
- I5 vs moss selection: moss on dark surface is 2.70:1, so a selection on a surface also carries a check mark. [D62]
- I1 vs DESIGN outline: Material borders (text fields, off switch) use the muted colour; chip and button borders keep the outline, as their text identifies them. [DESIGN 2] [D62]
- I1 vs learning dots and wizard bars under 3:1: allowed, because the same count is in text beside them. [D62]
- P1 vs brand moss: a fine plant is a surface tile with a moss chip; full moss only for the plant-name block and a selected tile. [DESIGN 5] [DESIGN 9.8]
- I7 vs the brief's "confidence" on the plant view: shown as "Still learning Boris: 3 of about 8 answers" with dots, never the word. [BRIEF 8] [DESIGN 1.3] [DESIGN 5]
- I9 vs the default Boris voice: soil answers and hints, toxicity, and "what it needs" lines stay plain in both voices. [D52] [D59] [D82] [D88]
- DESIGN vs mockup on buttons on a state block: DESIGN says surface fill, the owner chose the mockup's white with dark ink in both themes. [DESIGN 5] [D41]
- DESIGN vs a mockup elsewhere: the spec wins by default; D41 is a one-off for Today. [DESIGN header] [D41] [owner]
