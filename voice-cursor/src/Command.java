package dev.arrow.cursor;

import java.util.Locale;

final class Command {
    private long until;
    String accept(String input, long now) {
        String word = input.toLowerCase(Locale.ROOT).trim().replaceFirst("[.!?]$", "");
        boolean pending = now < until;
        until = 0;
        switch (word) {
            case "click": case "tap": case "click a pic": case "take a picture": case "take a photo":
                until = now + 8000;
                return "review";
            case "long press":
                until = now + 8000;
                return "review long";
            case "confirm": return pending ? "execute" : "";
            case "stop": case "stop listening": return "stop";
            case "go back": return "back";
            case "go home": return "home";
            case "scroll up": case "scroll down": case "back": case "home":
            case "center": case "cancel": return word;
            case "centre": return "center";
            case "open whats app": return "open whatsapp";
            default:
                if (word.matches("(move )?(up|down|left|right)( a little| a lot)?"))
                    return word.replaceFirst("^move ", "");
                if (word.matches("open [\\p{L}0-9][\\p{L}0-9 +'-]{0,47}")) return word;
                return "";
        }
    }
}
