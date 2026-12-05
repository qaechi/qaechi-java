package io.github.qaechi.contracts;

/** Version of the wire contract these records implement. */
public final class Contract {

    /** The {@code specVersion} of every message in this version of the contract. */
    public static final String SPEC_VERSION = "1";

    private Contract() {
    }

    /**
     * The spec version to use for a message: {@link #SPEC_VERSION} when absent.
     *
     * @param specVersion the value read from a message, or null
     * @return {@link #SPEC_VERSION}
     * @throws IllegalArgumentException for any other major version
     */
    static String specVersion(String specVersion) {
        if (specVersion == null || SPEC_VERSION.equals(specVersion)) {
            return SPEC_VERSION;
        }
        throw new IllegalArgumentException("unsupported specVersion " + specVersion + "; this reader knows "
                + SPEC_VERSION);
    }
}
