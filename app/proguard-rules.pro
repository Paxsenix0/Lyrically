-classobfuscationdictionary obfuscation/classnames.txt
-obfuscationdictionary obfuscation/members.txt

-overloadaggressively
-dontusemixedcaseclassnames
-repackageclasses ''

-keep public class com.paxsenix.lyrically.** extends android.app.Activity
-keep public class com.paxsenix.lyrically.** extends android.app.Service
-keep public class com.paxsenix.lyrically.** extends android.content.BroadcastReceiver
-keep public class com.paxsenix.lyrically.** extends android.app.Application
-keep public class com.paxsenix.lyrically.** extends android.content.ContentProvider

# Keep custom View constructors invoked by LayoutInflater
-keepclasseswithmembers class com.paxsenix.lyrically.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep Gson models & generic signatures
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.paxsenix.lyrically.model.** { *; }

# Keep TagLib JNI classes & native methods
-keep class com.kyant.taglib.** { *; }

# Keep Kuromoji classes used for on-demand IPADIC dictionary loading
-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**
