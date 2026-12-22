# Console-VN PC ports on our stack (Wine 11.9): what will break

2026-12-22. Method: ProtonDB report dump (bdefore/protondb-data, reports_nov1_2026), umu-protonfixes, Proton script, web pages,
Wine 11.9 source, lab. Nothing was tested on the phone. No game was downloaded or run. (draft, being extended)

## Findings (draft)
- ProtonDB video failures are mostly Proton's missing WMV/H.264 licences; they do not transfer to us.
- ANONYMOUS;CODE: H.264 MF videos blank on Proton (Proton issue 7083); voices missing without native XAudio 2.9.
- WITCH ON THE HOLY NIGHT: Proton sets "heapdelayfree" for 2052410; vanilla Wine has no such switch.
