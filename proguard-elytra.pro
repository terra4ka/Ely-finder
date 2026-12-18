# Strong ProGuard obfuscation for the client mod.
# Keep runtime compatibility as the priority: ProGuard is not a string-encryption
# or control-flow-flattening product, and those transformations are not enabled here.
# Do not preserve source/line/local-variable debug metadata.
-keepattributes Exceptions,InnerClasses,Signature,Deprecated,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations,AnnotationDefault,EnclosingMethod,NestHost,NestMembers,Record

# Keep required runtime metadata and avoid shrinking/optimizing unknown Minecraft APIs.
-dontshrink
# Preserve optimization safety for Fabric/Minecraft callbacks and virtual overrides.
# Obfuscation remains enabled; shrinking/bytecode optimization are deliberately disabled.
-dontoptimize
-dontwarn **
-ignorewarnings
-useuniqueclassmembernames
-overloadaggressively
-dontusemixedcaseclassnames
-adaptclassstrings
-repackageclasses 'ef'

# Use short, non-descriptive identifiers rather than sequential readable names.
-obfuscationdictionary tools/proguard-dictionary.txt
-classobfuscationdictionary tools/proguard-dictionary.txt

# Fabric reads this entrypoint class from fabric.mod.json.
-keep public class com.elytrafinder.ElytraFinderClient {
    public <init>();
    public void onInitializeClient();
}

# Gson persists these public config field names in elytrafinder.json.
-keepclassmembers class com.elytrafinder.config.ElytraConfig {
    public <fields>;
}

-adaptresourcefilecontents fabric.mod.json

# Ensure no source filename/debug metadata is exposed in emitted class files.
-renamesourcefileattribute x

# Keep Minecraft Screen overrides stable; ProGuard does not have Minecraft
# and Fabric as library inputs, so it cannot safely identify every override.
-keepclassmembers class com.elytrafinder.ui.ElytraMenuScreen {
    <methods>;
}
