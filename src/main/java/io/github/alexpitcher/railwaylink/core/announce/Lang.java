package io.github.alexpitcher.railwaylink.core.announce;

import java.util.Locale;

/**
 * The language a station's text announcements are written in. Wording only; no voice. Each phrase says exactly what the English one says and no more:
 * nothing is added that the service data does not support.
 */
public enum Lang {
    EN("en", "English"), FR("fr", "Français"), DE("de", "Deutsch"), ES("es", "Español"), RU("ru", "Русский");

    private final String code, label;
    Lang(String code, String label) { this.code = code; this.label = label; }
    public String code() { return code; }
    public String label() { return label; }

    /** The language for a stored code; English for null, blank or unknown (a station that has never been set). */
    public static Lang of(String code) {
        if (code != null) for (Lang l : values()) if (l.code.equals(code.toLowerCase(Locale.ROOT))) return l;
        return EN;
    }

    /** The first of a country's languages (BorderLink lists them in order) that this mod can write announcements in; null when it supports none. */
    public static Lang firstSupported(java.util.List<String> countryLanguages) {
        if (countryLanguages != null) for (String c : countryLanguages) for (Lang l : values()) if (l.code.equalsIgnoreCase(c)) return l;
        return null;
    }

    public Lang next() { return values()[(ordinal() + 1) % values().length]; }

    String held(String st) {
        return switch (this) {
            case EN -> "Attention please. A service calling at " + st + " is being held and will leave late. We apologise for the delay.";
            case FR -> "Votre attention, s'il vous plaît. Un train desservant " + st + " est retenu et partira en retard. Nous nous excusons pour ce retard.";
            case DE -> "Achtung bitte. Ein Zug mit Halt in " + st + " wird zurückgehalten und fährt verspätet ab. Wir bitten um Entschuldigung.";
            case ES -> "Atención, por favor. Un tren con parada en " + st + " está retenido y saldrá con retraso. Disculpen las molestias.";
            case RU -> "Внимание! Поезд с остановкой на станции " + st + " задерживается и отправится с опозданием. Приносим извинения за задержку.";
        };
    }

    String released(String st, String late) {
        return switch (this) {
            case EN -> "A delayed service calling at " + st + " is now departing" + late + ".";
            case FR -> "Un train en retard desservant " + st + " part maintenant" + late + ".";
            case DE -> "Ein verspäteter Zug mit Halt in " + st + " fährt jetzt ab" + late + ".";
            case ES -> "Un tren con retraso con parada en " + st + " sale ahora" + late + ".";
            case RU -> "Задержанный поезд с остановкой на станции " + st + " отправляется" + late + ".";
        };
    }

    String cancelled(String st) {
        return switch (this) {
            case EN -> "Attention please. A service calling at " + st + " has been cancelled. We apologise for the inconvenience.";
            case FR -> "Votre attention, s'il vous plaît. Un train desservant " + st + " est supprimé. Nous nous excusons pour la gêne occasionnée.";
            case DE -> "Achtung bitte. Ein Zug mit Halt in " + st + " fällt aus. Wir bitten um Entschuldigung.";
            case ES -> "Atención, por favor. Un tren con parada en " + st + " ha sido cancelado. Disculpen las molestias.";
            case RU -> "Внимание! Поезд с остановкой на станции " + st + " отменён. Приносим извинения за неудобства.";
        };
    }

    String blocked(String st) {
        return switch (this) {
            case EN -> "Attention please. A service calling at " + st + " is unable to depart at present.";
            case FR -> "Votre attention, s'il vous plaît. Un train desservant " + st + " ne peut pas partir pour le moment.";
            case DE -> "Achtung bitte. Ein Zug mit Halt in " + st + " kann derzeit nicht abfahren.";
            case ES -> "Atención, por favor. Un tren con parada en " + st + " no puede salir por el momento.";
            case RU -> "Внимание! Поезд с остановкой на станции " + st + " пока не может отправиться.";
        };
    }

    String underAMinute() {
        return switch (this) {
            case EN -> ", less than a minute late";
            case FR -> ", avec moins d'une minute de retard";
            case DE -> ", weniger als eine Minute verspätet";
            case ES -> ", con menos de un minuto de retraso";
            case RU -> ", с опозданием менее минуты";
        };
    }

    String minutesLate(long m) {
        return switch (this) {
            case EN -> ", about " + m + (m == 1 ? " minute" : " minutes") + " late";
            case FR -> ", avec environ " + m + (m == 1 ? " minute" : " minutes") + " de retard";
            case DE -> ", etwa " + m + (m == 1 ? " Minute" : " Minuten") + " verspätet";
            case ES -> ", con unos " + m + (m == 1 ? " minuto" : " minutos") + " de retraso";
            case RU -> ", с опозданием около " + m + " мин.";
        };
    }

    /** "The Red Line service to Beta is arriving at platform 2." */
    String arriving(String route, String dest, String platform) {
        boolean r = route != null && !route.isBlank(), d = dest != null && !dest.isBlank(), p = platform != null && !platform.isBlank();
        return switch (this) {
            case EN -> "The " + (r ? route + " " : "") + "service" + (d ? " to " + dest : "") + " is arriving" + (p ? " at platform " + platform : "") + ".";
            case FR -> "Le train " + (r ? route + " " : "") + (d ? "vers " + dest + " " : "") + "arrive" + (p ? " voie " + platform : "") + ".";
            case DE -> "Der Zug " + (r ? route + " " : "") + (d ? "nach " + dest + " " : "") + "fährt ein" + (p ? " auf Gleis " + platform : "") + ".";
            case ES -> "El tren " + (r ? route + " " : "") + (d ? "a " + dest + " " : "") + "está llegando" + (p ? " a la vía " + platform : "") + ".";
            case RU -> "Поезд " + (r ? route + " " : "") + (d ? "до станции " + dest + " " : "") + "прибывает" + (p ? " на путь " + platform : "") + ".";
        };
    }

    /** A route now calls at a different platform of this station than it did a moment ago (seen in MTR's own data). */
    public String platformChanged(String route, String station, String from, String to) {
        boolean r = route != null && !route.isBlank();
        return switch (this) {
            case EN -> "Platform change: " + (r ? "the " + route + " service" : "a service") + " now calls at platform " + to + " at " + station + ", instead of platform " + from + ".";
            case FR -> "Changement de voie : " + (r ? "le train " + route : "un train") + " s'arrête désormais voie " + to + " à " + station + ", et non voie " + from + ".";
            case DE -> "Gleisänderung: " + (r ? "der Zug " + route : "ein Zug") + " hält in " + station + " jetzt auf Gleis " + to + " statt auf Gleis " + from + ".";
            case ES -> "Cambio de vía: " + (r ? "el tren " + route : "un tren") + " para ahora en la vía " + to + " de " + station + ", en lugar de la vía " + from + ".";
            case RU -> "Изменение пути: " + (r ? "поезд " + route : "поезд") + " теперь прибывает на станцию " + station + " на путь " + to + " вместо пути " + from + ".";
        };
    }

    public String borderClosed(String from, String to) {
        return switch (this) {
            case EN -> "Attention please. The border crossing from " + from + " to " + to + " is closed.";
            case FR -> "Votre attention, s'il vous plaît. Le poste frontière de " + from + " vers " + to + " est fermé.";
            case DE -> "Achtung bitte. Der Grenzübergang von " + from + " nach " + to + " ist geschlossen.";
            case ES -> "Atención, por favor. El paso fronterizo de " + from + " a " + to + " está cerrado.";
            case RU -> "Внимание! Пограничный переход из " + from + " в " + to + " закрыт.";
        };
    }

    public String borderMaintenance(String from, String to) {
        return switch (this) {
            case EN -> "Attention please. The border crossing from " + from + " to " + to + " is out of service for maintenance.";
            case FR -> "Votre attention, s'il vous plaît. Le poste frontière de " + from + " vers " + to + " est hors service pour maintenance.";
            case DE -> "Achtung bitte. Der Grenzübergang von " + from + " nach " + to + " ist wegen Wartungsarbeiten außer Betrieb.";
            case ES -> "Atención, por favor. El paso fronterizo de " + from + " a " + to + " está fuera de servicio por mantenimiento.";
            case RU -> "Внимание! Пограничный переход из " + from + " в " + to + " не работает из-за технического обслуживания.";
        };
    }

    public String borderReopened(String from, String to) {
        return switch (this) {
            case EN -> "The border crossing from " + from + " to " + to + " has reopened.";
            case FR -> "Le poste frontière de " + from + " vers " + to + " est de nouveau ouvert.";
            case DE -> "Der Grenzübergang von " + from + " nach " + to + " ist wieder geöffnet.";
            case ES -> "El paso fronterizo de " + from + " a " + to + " ha vuelto a abrirse.";
            case RU -> "Пограничный переход из " + from + " в " + to + " снова открыт.";
        };
    }

    String terminatesHere() {
        return switch (this) {
            case EN -> "This train terminates here.";
            case FR -> "Ce train termine son parcours ici.";
            case DE -> "Dieser Zug endet hier.";
            case ES -> "Este tren termina aquí.";
            case RU -> "Этот поезд дальше не идёт.";
        };
    }
}
