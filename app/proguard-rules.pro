# Project-specific R8 rules for the app. The rules that ONNX Runtime and OpenCV need come with
# :idcard-ppocr (its consumer-rules.pro); nothing else here uses reflection or JNI.
# 应用自身的 R8 规则。ONNX Runtime 和 OpenCV 所需的规则随 :idcard-ppocr 提供（其
# consumer-rules.pro）；这里没有其他使用反射或 JNI 的代码。
# https://developer.android.com/build/shrink-code
