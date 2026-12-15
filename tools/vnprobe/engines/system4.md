# AliceSoft System 4 (Rance 7+, Evenicle...)

xsystem4 (https://github.com/nunuhara/xsystem4) reimplements the movie HLL libraries `PlayMovie` and
`DrawMovie` (`src/hll/PlayMovie.c`, `src/hll/DrawMovie.c`) on top of `movie_load()`, with two backends:
`src/movie_plmpeg.c` (pl_mpeg: "not a MPEG-PS file" otherwise, i.e. MPEG-1 video + MP2 in a program
stream) and `src/movie_ffmpeg.c`. So System 4 movies are MPEG-PS files decoded by the game's HLL DLL.
Which Windows API the original `PlayMovie.dll`/`DrawMovie.dll` use is unverified (AliceSoft's own decoder
or DirectShow). Rance 7 works (Status). Relevant VNprobe coverage: `ds.decode.mpeg1_mp2.mpg`,
`engine.ds.texrenderer24.mpeg1_mp2.mpg`.
