# Expanded Android security review

This is a source- and test-level review, not a Play approval or certification.
Record release-specific manifest, package and APK checks separately.

- **Android scope.** Existing Bluetooth inspection remains optional and
  narrowly read-only. The independent test fixture handles its own synthetic
  scene only; it cannot read arbitrary app hierarchies, screenshots or
  credential fields. It does not add a device-wide AccessibilityService,
  gesture API, screen capture, overlay service, or remote-control endpoint.
- **User authority.** Guide never taps on the user's behalf. The controlled
  Agent demonstration requires a visible handoff and exact one-use approval
  for each just-observed target. Changed layout, stale observations, expiry,
  blur and Stop invalidate pending action. Model text and screen labels are
  never approvals. The Battery Saver flow only reads native state and opens a
  reviewed Settings page; only the user can change the setting.
- **Fixture trust.** Only the explicit synthetic package/component is allowed.
  Verify the calling identity and matching certificate before accepting a
  session, and bind results to the issued session. Release test signing is
  suitable only for designated test devices. It cannot establish production
  trust or authorize actions on private data. Never expose private app content
  through the fixture.
- **Screens and camera.** Screenshot intake and system camera are user
  initiated. A camera return is validated and reviewed in memory before use.
  A photo cannot verify screen progress. Vision relay sends only the approved
  crop and question. No hidden screenshot service or unreviewed camera upload.
- **Storage and sharing.** Device-backed storage is opt-in where specified.
  Local memory is not silently attached to a provider request. Export shows
  exact selected chat text, excludes the private summary and archive
  metadata, and checks recognizable/current relay credentials before the OS
  share chooser. The receiving app is chosen outside Arrow.
- **Desktop.** The phone no longer accepts stale PC callbacks once it leaves
  foreground. It cancels the local operation and clears screen/click state;
  cancellation cannot undo a request already received by the PC. A click
  interrupted during that handoff has an unknown outcome until the user checks.
- **Distribution.** Verify each profile's signer, permission manifest, exact
  package visibility, version, ABI, embedded bundle, checksum, and its matching
  source checkpoint. Use reproducible locked installs and separate test logs.
  Never put API credentials or signing keys in a committed tree or artifact.

See [device acceptance](expanded-android-validation.md) for negative
and cancellation cases. Existing model-provider and Android compatibility
limits remain documented in [the feature matrix](../FEATURE_STATUS.md).
