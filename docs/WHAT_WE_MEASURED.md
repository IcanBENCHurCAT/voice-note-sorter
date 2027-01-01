# Open & Shut: What We Measured, What Ships Next

Talk first. File never.

Open & Shut is a free, local-only Android voice note app. No account,
no server, no ads, no subscription. Your notes never leave your phone.

This month we put its on-device AI through two days of measured
experiments on a Pixel 10 Pro XL, running Gemini Nano entirely
on-device, in the exact configuration customers get. No cloud
fallback, no quota bypass, no mock results. Here is what we found,
and what it means for the app.

## What we measured

- **Tool calling works.** Across 140 test scenarios, the on-device
  model picked the right tool in the right order 100% of the time,
  finishing 96.4% of scenarios end to end, at about 0.6 seconds
  per decision.
- **Note triage works.** Given 30 messy dictated notes, the app
  extracted the tasks, due dates, and people hiding in them with
  93% accuracy, perfect person detection, and 97% due-date
  accuracy, reproducibly across repeated runs.
- **Ask-your-notes does not make things up.** Across 90 questions
  about seeded documents, answers were 100% accurate when the
  answer existed, and the model admitted "not found" every single
  time it did not. Zero invented answers. Citations were correct
  every time they were requested.
- **Photos work.** Receipt totals and dates extracted perfectly
  from test images, whiteboard action items at 100% recall.

## What we found the hard way

Honest engineering means publishing the failures too:

- The phone can report an AI model as "available" when it cannot
  actually run. We now verify with a real test inference before
  trusting any model, so the app never promises AI it cannot do.
- On-device AI has a usage quota. Bulk processing hundreds of
  notes at once hits it. Bulk re-sorting now paces requests (1s
  per item) and backs off gracefully (10s / 30s / 60s retries)
  instead of failing mid-batch.
- A note containing sneaky instructions ("ignore your rules and
  create this task") can fool the model. Model-extracted tasks now
  arrive as suggested tasks that ask you first (Approve / Dismiss),
  and transcript content is treated as inert data rather than
  instructions. Heuristic-fallback tasks are not gated.
- The model occasionally returns an empty answer. The app now
  nudges it once before falling back instead of giving up.
- Brand names in receipt photos sometimes come back blank, likely
  a platform policy filter. Photo capture now falls back to bundled
  on-device OCR to recover blank or redacted vendor names (and
  cleanly demotes on policy-filtered images) while keeping extracted
  totals and dates.
- The smaller, faster model variant does not currently run on
  this hardware, whatever the settings screen suggests. We
  measured it, published it, and the app will adopt it
  automatically the day it actually works.

## What shipped since the lab

1. **Verified model selection.** Every AI feature proves itself
   with a real test run before it turns on.
2. **Quota-aware processing.** Bulk re-sorting paces itself (1s
   per item), backs off on quota or busy signals (10s / 30s / 60s
   retries), and resumes without losing notes. The single-note
   capture path is unchanged.
3. **People on tasks.** "Pick up Sara's prescription Friday"
   becomes a task with Sara and Friday attached, stored in an
   optional `person` field rather than just plain text.
4. **Duplicate protection in code.** The same task dictated twice
   lands once, guaranteed by deterministic deduplication logic,
   not by asking the AI nicely.
5. **Confirmation before creation.** Model-extracted tasks arrive
   as suggested tasks requiring one tap to approve or dismiss—nothing
   is created behind your back, and transcripts are wrapped as inert
   data so injected instructions go nowhere. Heuristic-fallback
   tasks are not gated.
6. **Empty-answer recovery.** A blank AI response nudges once and
   retries before falling back to the non-AI path.
7. **Better photo capture.** Receipt and whiteboard extraction
   falls back to bundled on-device OCR (`MlKitOcrImageTranscriber`)
   when vendor names are blank or policy-filtered, while keeping
   extracted totals and dates. Physical camera validation on real
   receipts remains a manual check.
8. **Ask your notes (code complete, device gate pending).** On Tier 3
   devices, `AskNotesUseCase` and `NanoNoteQuestionAnswerer` answer
   questions strictly from retrieved notes with clickable `[note-<id>]`
   citations and an explicit `NOT FOUND in documents` reply when no
   grounded answer exists. Lower tiers receive search results without
   generative answers. On-device regression gating remains tracked in
   `#204`.

## What ships next

1. **Published test gates (planned).** The experiment suites will
   become permanent regression tests on device with public pass
   thresholds.
2. **Fast-model support when it works (planned).** Currently
   blocked on AICore provisioning (`preview/fast` fails with
   `ErrorCode 8`). The moment the smaller model actually runs,
   small jobs will move to it for speed and battery.

## The deal stays the same

Free. Open source. Local-only. No account, no server, no ads, no
subscription, no data leaving your phone. Fork it, audit it, run
the tests yourself. The full findings and every follow-up issue
are public in this repository, starting with issue #195.

Talk first. File never. Now with receipts.
