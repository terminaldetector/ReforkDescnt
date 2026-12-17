package com.terminaldetector.drmd.client.config;

/** A local preference. Never changes Minecraft's locale or a server setting. */
public enum ModLanguage {
    AUTO("auto"), ENGLISH("en_us"), RUSSIAN("ru_ru");

    public final String code;

    ModLanguage(String code) {
        this.code = code;
    }

    static ModLanguage read(String value) {
        for (var language : values()) {
            if (language.code.equalsIgnoreCase(value.trim())) return language;
        }
        return AUTO;
    }

    public ModLanguage next() {
        return switch (this) {
            case AUTO -> ENGLISH;
            case ENGLISH -> RUSSIAN;
            case RUSSIAN -> AUTO;
        };
    }
}
