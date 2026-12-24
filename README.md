# Which games work

This branch holds the list the VNlator app shows in "Compatibility test mode". It has no code.

- `tested.json`: the list kept by the people who maintain the app. One entry per game: title, other titles,
  VNDB id, status (`works`, `minor`, `broken`, `untested`), movies (`works`, `broken`, `none`, `unknown`),
  a short note, the app build and the date it was checked.
- `reports/`: one file per upload from a phone, made by a test run in the app.

The app reads both without a login. The newest result of a game wins.

## Sending a result
After a test run, tap "Upload results" in the app. Your browser opens GitHub with the file filled in; tap
"Commit changes". You need a GitHub account. Everything here is public. A report holds: game titles, VNDB ids,
how each game did, phone model, chip, GPU, Android and app version. No logs, no folder paths, no names of yours.

## Editing by hand
Change `tested.json` on the GitHub web page. Keep it valid JSON (schema 1). Write the date as `2026-12-24`.
Delete a file under `reports/` to remove a wrong report.
