# Failure reports (Android)

`diagnostics/FailureReporter` posts crashes and a few failed sync steps to the developer's failure-report endpoint, so
that a broken sync gets noticed. SurfSense is a screen-time tracker, so the rule is strict: nothing about what the
person uses may leave the phone through this path.

## Inactive by default

No crash handler, no storage and no network unless the build has `surfsense.reporterKey` in `android/local.properties`
(gitignored, blank by default, never committed). It is also always off in debug builds, under test runners and in test
labs (Play pre-launch reports). There is no in-app switch.

```
# android/local.properties (not committed)
surfsense.reporterKey=<the key registered for the app "surfsense">
```

## What is sent

App version, Android version and SDK level, device maker and model (never the device name the user chose), a flow name,
a fixed reason code, an HTTP status number, the exception class and code locations (class, method, file, line). The server
sees the request's IP address, as any server does. No install or user identifier is sent.

Never sent, and covered by `FailureSanitizerTest`: package or app names, websites, window titles, URLs, categories,
durations, the device name, the device id or API key. Exception messages are not forwarded at all, apart from `HTTP <status>`
and POSIX error codes, because a message can quote a package name, a host or JSON from the server. Only code locations
identify a failure. Context keys other than `status` and `thread` are dropped.

## Flows

| Flow | Reported when |
|---|---|
| `uncaught` (kind `crash`) | the app crashed |
| `device.register` | registering this install failed: server error or rejection, unreadable answer, no key issued |
| `usage.categories` | sorting apps into categories was rejected by the server |
| `usage.submit` | sending the day's totals was rejected by the server |
| `usage.sync` | the background sync threw, or kept asking to retry until it gave up |

Not reported: offline and dropped connections, cancellations, HTTP 429. Limits per install: the same failure once an hour,
3 per flow per hour, 10 a minute, 30 a day (crashes are exempt from the daily limit).

## Before a build with a key is released

The privacy policy and the Play Data safety form must declare crash logs (see the pull request that added this).
