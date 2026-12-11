# R8/ProGuard rules applied to apps that consume this library.
# 应用于使用本库的应用的 R8/ProGuard 规则。

# ONNX Runtime: its JNI library creates Java objects and reads fields by name (OnnxTensor,
# OrtSession results, OrtException, ...). onnxruntime-android ships rules for its telemetry
# classes only, so keep the whole (small) Java API.
# ONNX Runtime：其 JNI 库按名称创建 Java 对象和读取字段（OnnxTensor、OrtSession 结果、OrtException
# 等）。onnxruntime-android 只为其遥测类提供规则，因此保留整个（很小的）Java API。
-keep class ai.onnxruntime.** { *; }

# OpenCV: JNI functions are bound by class and method name, and the native code throws
# org.opencv.core.CvException by name. The OpenCV AAR ships no rules. Classes that the app does
# not use may still be removed.
# OpenCV：JNI 函数按类名和方法名绑定，原生代码按名称抛出 org.opencv.core.CvException。OpenCV 的
# AAR 不提供规则。应用未使用的类仍可被移除。
-keepclasseswithmembers,includedescriptorclasses class org.opencv.** {
    native <methods>;
}
-keep class org.opencv.core.CvException { *; }
