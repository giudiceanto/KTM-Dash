package it.antoniogiudice.ktm690dash;

public final class DashUpdatesTest {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    public static void main(String[] args) {
        check(DashUpdates.supportsPackage("it.antoniogiudice.ktm690dash"), "Galaxy release");
        check(DashUpdates.supportsPackage("it.antoniogiudice.ktm690dash.stock"), "Global release");
        check(!DashUpdates.supportsPackage("it.antoniogiudice.ktm690dash.dev"), "no Dev updater");
        check("0.4.38".equals(DashUpdates.baseVersion("0.4.38-global", true)), "Global suffix");
        check(DashUpdates.baseVersion("0.4.38-global", false) == null, "Galaxy version parsing");
        check(DashUpdates.baseVersion("0.4.38-global-global", true) == null, "invalid version");
        check(DashUpdates.newer("0.4.39", DashUpdates.baseVersion("0.4.38-global", true)), "newer Global");
        check(!DashUpdates.newer("0.4.39", DashUpdates.baseVersion("0.4.39-global", true)), "same version");
        check("KTMDashOS-0.4.39-global.apk".equals(DashUpdates.apkName("0.4.39", true)), "Global asset only");
        check("KTMDashOS-0.4.39.apk".equals(DashUpdates.apkName("0.4.39", false)), "Galaxy asset only");
        System.out.println("DashUpdatesTest OK");
    }
}
