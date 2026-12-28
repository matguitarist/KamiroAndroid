# Kamiro itself uses no reflection. smbj does, through the bus its lines and sessions talk on (mbassador): it looks for
# methods marked @Handler, and makes the classes that call them by their constructor.
-keepattributes RuntimeVisibleAnnotations
-keep @interface net.engio.mbassy.listener.* { *; }
-keepclassmembers class com.hierynomus.** { @net.engio.mbassy.listener.Handler <methods>; }
-keep class * extends net.engio.mbassy.dispatch.HandlerInvocation { <init>(net.engio.mbassy.subscription.SubscriptionContext); }
-keep enum net.engio.mbassy.listener.* { *; }
# Parts of them Android doesn't have, and Kamiro never reaches: expressions in filters, Kerberos.
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
