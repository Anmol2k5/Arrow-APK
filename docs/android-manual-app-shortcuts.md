# Manual app shortcuts

In **This Phone → Chat → Manual app shortcuts**, select **Preview YouTube** or
**Preview Calculator**. Confirm the exact installed package shown inline. A
successful handoff says Android accepted the launch request, not that Arrow
observed the destination or completed a task.

Only these launcher packages are queried: `com.google.android.youtube`,
`com.google.android.calculator`, and `com.android.calculator2`. These are
package-visibility declarations, not permissions. Calculator is unavailable on
unsupported OEM variants, or if multiple eligible launcher components remain.
The expected package must have an enabled, exported launcher; Arrow does not
independently authenticate its publisher. No links, extras, account data,
app names from the model, external input, or new permissions are involved.
The short-lived native preview is bound to the foreground Activity, the exact
component and a one-use token. Blur, expiry, replacement or cancellation
invalidates it. Android re-resolves the destination at confirmation and does
not use a chooser or a fallback.

For combined device testing, verify an installed supported app shows the
right package and launches only after **Open**. On a device without that
package, verify a generic unavailable message and no fallback. Verify that
Cancel, switching away, and waiting 15 seconds cannot launch. Do not use an
intermediate build; these checks are part of the final device pass.
