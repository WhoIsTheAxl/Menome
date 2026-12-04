package com.localapi;

/**
 * Menome's asset hosting — the single place this server's asset links live.
 *
 * Volkr-Learn's copy fetched every pack from
 *   github.com/Disable-OP/Local-Blockman-GO-1.24.4/releases/download/localapi-assets/
 * Menome re-hosts the same bytes under its own release, so only the origin changes
 * here. File names and the pinned hashes stay identical, because the packs are the
 * same files (maps.tar.gz keeps PACK_SHA256 in MapAssets).
 *
 * Default: https://github.com/WhoIsTheAxl/Menome/releases/download/menome-assets/
 * Every value has a system-property override, which is also how the host-JVM tests
 * point the server at a `file:` URI.
 *
 * The packs are not uploaded to that release yet. Until they are, each download
 * fails its best-effort budget on boot and the server keeps answering with the
 * client's own values — the same graceful state Volkr-Learn had before its first
 * asset upload.
 */
final class AssetHosts {

    /** Repository that hosts Menome's assets on GitHub Releases. */
    static final String ORIGIN = System.getProperty(
            "menome.assets.origin", "https://github.com/WhoIsTheAxl/Menome");

    /** The one release tag that carries every asset pack. */
    static final String RELEASE_TAG = System.getProperty(
            "menome.assets.release", "menome-assets");

    /** .../releases/download/<tag> — no trailing slash. */
    static final String RELEASE_BASE = System.getProperty(
            "menome.assets.releaseBase",
            ORIGIN + "/releases/download/" + RELEASE_TAG);

    /** Official 1.24.4 maps pack — same bytes as Volkr-Learn's, same pinned sha256. */
    static final String MAPS_PACK_URL = System.getProperty(
            "menome.assets.mapPackUrl", RELEASE_BASE + "/maps.tar.gz");

    /** Skin catalog + icon bytes. */
    static final String SKINS_PACK_URL = System.getProperty(
            "menome.assets.iconPackUrl", RELEASE_BASE + "/skins.tar.gz");

    /** Dress/decorate pack; the pack name is also its asset name. */
    static String dressPackUrl(String packName) {
        return System.getProperty("menome.assets.dressPackUrl",
                RELEASE_BASE + "/" + packName);
    }

    /** One file inside the game-server release area. */
    static String gameServerUrl(String name) {
        return System.getProperty("menome.assets.gsReleaseBase", RELEASE_BASE)
                + "/" + name;
    }

    private AssetHosts() {}
}
