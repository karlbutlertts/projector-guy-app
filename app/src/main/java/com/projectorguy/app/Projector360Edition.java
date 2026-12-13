package com.projectorguy.app;

/** Edition identity from Karl's two verified H723 units; no IP or serial mapping. */
final class Projector360Edition {
    static String identify(String device, String hardware, String firmware) {
        if (!"sun50iw15p1".equals(hardware) || firmware == null
                || !firmware.startsWith("BL360_H723_")) return "unknown";
        if ("uiw4068pxm".equals(device)) return "white";
        if ("adt3".equals(device)) return "black";
        return "unknown";
    }
}
