"""Check that the optional local AI backend cannot leak into the base build."""

AICORE_PERMISSION = "com.google.android.apps.aicore.service.BIND_SERVICE"


def validate_nano_manifest(profile: str, permissions: set[str], sdk: str | None) -> None:
    if profile not in ("base", "nano"):
        raise ValueError(f"unknown profile {profile!r}")
    try:
        level = int(sdk or "")
    except ValueError as error:
        raise ValueError(f"invalid minSdkVersion {sdk!r}") from error
    if profile == "nano":
        if level < 26:
            raise ValueError("Gemini Nano requires minSdkVersion >= 26")
        if AICORE_PERMISSION not in permissions:
            raise ValueError("Gemini Nano preview missing its AICore bind permission")
    else:
        if level != 24:
            raise ValueError(f"base APK must retain minSdkVersion 24; got {level}")
        if AICORE_PERMISSION in permissions:
            raise ValueError("base APK unexpectedly requests the optional AICore bind permission")
