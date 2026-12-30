package com.teammoeg.immersiveindustry.content.power;

/** Top views, front at bottom. C is the hammer point, dots are air, spaces are outside. */
enum TowerLayout {
    NATURAL("base", "wide", "transition", "neck", "neck", "transition", "wide"),
    ELECTRIC("support", "radiators", "roof");

    final String[][] layers;
    final int radius;

    TowerLayout(String... names) {
        layers = new String[names.length][];
        for (int i = 0; i < names.length; i++) {
            layers[i] = switch (names[i]) {
                case "base" -> new String[]{" SSS ", "S...S", "S...S", "S...S", " SCS "};
                case "wide" -> new String[]{" ### ", "#...#", "#...#", "#...#", " ### "};
                case "transition" -> new String[]{" ### ", "#####", "##.##", "#####", " ### "};
                case "neck" -> new String[]{"     ", " ### ", " #.# ", " ### ", "     "};
                case "support" -> new String[]{"SSS", "S.S", "SCS"};
                case "radiators" -> new String[]{"RRR", "R.R", "RRR"};
                case "roof" -> new String[]{"MMM", "MGM", "MMM"};
                default -> throw new IllegalArgumentException(names[i]);
            };
        }
        radius = layers[0].length / 2;
    }

    static String material(char symbol) {
        return switch (symbol) {
            case 'S' -> "steel_scaffolding_standard";
            case '#' -> "concrete";
            case 'R' -> "radiator";
            case 'M' -> "sheetmetal_steel";
            case 'G' -> "generator";
            default -> throw new IllegalArgumentException(String.valueOf(symbol));
        };
    }
}
