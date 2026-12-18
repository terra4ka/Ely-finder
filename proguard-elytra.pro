# Keep required attributes used by JVM/Fabric and preserve resource-based mod metadata.
-keepattributes *

# Do not shrink or optimize; only rename implementation classes and members.
-dontshrink
-dontoptimize
-dontwarn **
-ignorewarnings
-useuniqueclassmembernames
-overloadaggressively
-dontusemixedcaseclassnames
-renamesourcefileattribute SourceFile
-repackageclasses 'ef'

# Fabric reads this class name from fabric.mod.json.
-keep public class com.elytrafinder.ElytraFinderClient {
    public <init>();
    public void onInitializeClient();
}

# Gson persists these public field names in config/elytrafinder.json.
# The config class itself may be renamed and repackaged.
-keepclassmembers class com.elytrafinder.config.ElytraConfig {
    public <fields>;
}

-adaptresourcefilecontents fabric.mod.json

# Screen lifecycle methods override Minecraft's Screen methods. Keep their names
# even if ProGuard cannot resolve Minecraft's intermediary library signatures.
-keepclassmembers class com.elytrafinder.ui.ElytraMenuScreen {
    <methods>;
}
