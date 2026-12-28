package dev.turboism.mapping.verification.fixture;

/** Cross-package fixture for testing constructor accessibility verification at bind time. */
public class CrossPackageConstructorHost {

    public final String value;

    protected CrossPackageConstructorHost() {
        this.value = "protected";
    }

    CrossPackageConstructorHost(final String value) {
        this.value = value;
    }

    private CrossPackageConstructorHost(final int secret) {
        this.value = "private:" + secret;
    }
}
