package com.moddingfromamod.worker;

import java.util.List;

/** Test access to {@link WorkspaceTrust#keysFor} from another package. */
public final class WorkspaceTrustKeys {

    private WorkspaceTrustKeys() {
    }

    public static List<String> of(String dir, boolean windows) {
        return WorkspaceTrust.keysFor(dir, windows);
    }
}
