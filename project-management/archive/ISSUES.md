# Issues

| ID | Branch | Severity | Description | Status |
|----|--------|----------|-------------|--------|
| 1 | compat | major | VN movie playback (WA2, WMV3/WMA, software decode) ~60% CPU on 8 Elite and stutters. Target <=30%, smooth. HW decoding dropped. | assigned to compat |

Leads to verify (not reviewed yet):
- Updater targets upstream repo, not this fork.
- Update check may run on opening Settings without user action.
- Hard-coded API keys in a few files.
