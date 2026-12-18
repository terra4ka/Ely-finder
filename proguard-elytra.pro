# Keep required attributes used by JVM/Fabric and preserve resource-based mod metadata.
-keepattributes *

# Do not shrink or optimize; only rename implementation classes and members.
-dontshrink
-dontoptimize
-dontwarn **
-ignorewarnings
-useuniqueclassmembernames
-repackageclasses 'ef'

# Fabric reads this class name from fabric.mod.json.
-keep public class com.elytrafinder.ElytraFinderClient {
    public <init>();
    public void onInitializeClient();
}

# Gson persists these public field names in config/elytrafinder.json.
-keep class com.elytrafinder.config.ElytraConfig {
    public *;
}

# Keep the license format's public verifier APIs stable across obfuscated builds.
-keep public class com.elytrafinder.license.LicenseManager {
    public static boolean isLicensed();
    public static java.lang.String getStatus();
    public static java.lang.String getStoredKey();
    public static java.lang.String activate(java.lang.String);
}

-adaptresourcefilecontents fabric.mod.json

# Screen lifecycle methods override Minecraft's Screen methods. Keep their names
# even if ProGuard cannot resolve Minecraft's intermediary library signatures.
-keepclassmembers class com.elytrafinder.ui.ElytraMenuScreen {
    <methods>;
}
