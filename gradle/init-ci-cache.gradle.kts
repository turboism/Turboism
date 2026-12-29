// CI-only Gradle init script: shorten local build-cache retention from Gradle's
// default 7 days to 1 day so ~/.gradle/caches/build-cache-1 does not accumulate
// stale task outputs across CI runs, while leaving local developer defaults intact.
beforeSettings { caches { buildCache.setRemoveUnusedEntriesAfterDays(1) } }
