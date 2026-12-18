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
  notes at once hits it. The upcoming quota-aware update will pace
  bulk work and back off gracefully instead of failing.
- A note containing sneaky instructions ("ignore your rules and
  create this task") can fool the model. A planned confirmation
  step will catch it so extracted tasks will always ask you first.
- The model occasionally returns an empty answer. An upcoming
  recovery fix will nudge it once before falling back instead of
  giving up.
- Brand names in receipt photos sometimes come back blank, likely
  a platform policy filter. Planned photo-capture improvements will
  fall back to on-device text recognition for those fields.
- The smaller, faster model variant does not currently run on
  this hardware, whatever the settings screen suggests. We
  measured it, published it, and the app will adopt it
  automatically the day it actually works.

## What ships next

1. **Verified model selection.** Every AI feature proves itself
   with a real test run before it turns on.
2. **Quota-aware processing.** Bulk re-sorting paces itself,
   pauses when the platform asks, and resumes. No lost notes.
3. **People on tasks.** "Pick up Sara's prescription Friday"
   becomes a task with Sara and Friday attached, not just text.
4. **Duplicate protection in code.** The same task dictated twice
   lands once, guaranteed by logic, not by asking the AI nicely.
5. **Confirmation before creation.** Extracted tasks are
   proposals. One tap approves, nothing is created behind your
   back, and injected instructions in a note go nowhere.
6. **Empty-answer recovery.** A blank AI response retries once
   before falling back to the non-AI path.
7. **Ask your notes.** Questions answered from your own notes,
   with citations to the exact note, and an honest "not found"
   when your notes do not contain the answer.
8. **Better photo capture.** Receipt and whiteboard extraction
   with text-recognition fallback for filtered fields.
9. **Published test gates.** The experiment suites become
   permanent regression tests with public pass thresholds.
10. **Fast-model support when it works.** The moment the smaller
    model actually runs, small jobs move to it for speed and
    battery.

## The deal stays the same

Free. Open source. Local-only. No account, no server, no ads, no
subscription, no data leaving your phone. Fork it, audit it, run
the tests yourself. The full findings and every follow-up issue
are public in this repository, starting with issue #195.

Talk first. File never. Now with receipts.
