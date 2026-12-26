# Screen-projection microbenchmark

Run `ARROW_KOTLINC=/path/to/kotlinc bash qa/perception/run-benchmark.sh` with JDK 17
and Kotlin 2.2.0. Builds and runs in a temporary directory; does not require Gradle, an APK,
a device, or connectivity. The 147-node synthetic search page includes a search field and
48 rows with nested images and labels. Only fixed non-user data is used. Each sample
constructs a fresh policy page, projects it, and checks the output count, editable element
and fingerprint shape (60 warm-ups, 150 measured trials per process).

On the development Linux JVM, three interleaved before/after process pairs, same heap and
fixture, yielded these medians across runs:

| Change | p50 | p95 | median allocated per projection |
|---|---:|---:|---:|
| Before | 4.69 ms | 12.47 ms | 4349 KiB |
| After | 3.23 ms | 6.54 ms | 1412 KiB |

These figures measure policy and projection only, not Android binder reads, device
inference, screen-to-speech time or battery. JIT and CPU contention affect timings. The
main reproducible improvement is fewer allocations; target uniqueness, withheld ancestors,
editable-value exclusion and per-snapshot freshness remain enforced.

The V3 bench additionally measures two operations on **separately constructed fresh** 146-node unfamiliar catalogs (48 indexed rows, one selected, no input field): conservative scene recognition, and “item below the selected one” → current revision-bound element. It requires the actual returned row to equal index 23 and the ID to belong to the measured revision. Warm-up is 60 iterations; the next 150 per operation are reported. It makes no inference calls, touches no Android service, captures no screen and measures no user or device activity.
