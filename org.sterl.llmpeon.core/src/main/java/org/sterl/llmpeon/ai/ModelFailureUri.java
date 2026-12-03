package org.sterl.llmpeon.ai;

import java.net.URI;

/**
 * Package-private safe URI representation for model-list failure messages.
 * Strips userinfo, query and fragment; never exposes body, headers or keys.
 */
final class ModelFailureUri {

    private ModelFailureUri() {}

    /** A safe display form: scheme+host+path only. */
    static String safeDisplay(URI uri) {
        if (uri == null) return "<unknown>";
        try {
            return new URI(uri.getScheme(), null, uri.getHost(),
                    uri.getPort(), uri.getPath(), null, null).toASCIIString();
        } catch (Exception e) {
            return "<invalid-uri>";
        }
    }
}
