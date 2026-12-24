package com.winlator.cmod.testlab

/*
 * What a result of the test suite is made of, for the report, the upload and the library. The suite itself is in its
 * own repository.
 */

enum class Stage { STARTING, INTRO, TITLE, STORY, FINISHED }

enum class MovieVerdict { PLAYED, BLACK, WHITE, FROZEN, STUTTER, CRASHED, UNCLEAR }

data class MovieResult(val name: String, val format: String, val source: String, val verdict: MovieVerdict, val seconds: Double,
                       /** Different pictures per second while it ran, as far as the samples can tell. */
                       val changesPerSecond: Double, val stage: Stage, val atMs: Long)

/** How a game did as a whole, best last. */
enum class Outcome { NOT_TESTED, NO_START, NO_PICTURE, CRASHED, HUNG, STARTS, REACHES_TITLE, PLAYS }
