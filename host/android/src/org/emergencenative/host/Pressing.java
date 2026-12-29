// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * One disc version (pressing) of a game that this build can install: its executable and the title update package
 * made for it. Several pressings of a game share this build when each one, with its own update applied, is the same
 * game code: that was checked on 2026-12-09 by generating the code from every pressing's executable plus its own
 * update with the same manifest and comparing the output, file for file.
 * The values are facts about the files, not the files.
 */
final class Pressing {
    /** Media ID in default.xex; SHA-256 of default.xex (or its first 12 digits, all an install message shows); the update package's file name; its SHA-256; SHA-256 of its default.xexp. */
    final String media, xexSha, tuName, tuSha, xexpSha;
    Pressing(String media, String xexSha, String tuName, String tuSha, String xexpSha) {
        this.media = media; this.xexSha = xexSha; this.tuName = tuName; this.tuSha = tuSha; this.xexpSha = xexpSha;
    }

    /** The pressing whose executable has this SHA-256, or null. */
    static Pressing byXex(Pressing[] all, String sha) {
        for (Pressing p : all) if (sha.startsWith(p.xexSha)) return p;
        return null;
    }

    /** The pressing whose update package has this SHA-256, or null. */
    static Pressing byTu(Pressing[] all, String sha) {
        for (Pressing p : all) if (p.tuSha.equals(sha)) return p;
        return null;
    }
}
