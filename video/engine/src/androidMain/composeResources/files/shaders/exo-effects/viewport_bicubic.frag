#version 100
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uInputSize;
varying highp vec2 imageUv;

// Catmull-Rom interpolation evaluated at a position between the middle two samples.
vec4 cubicWeights(float t) {
    float square = t * t;
    float cube = square * t;
    return vec4(
        -0.5 * t + square - 0.5 * cube,
        1.0 - 2.5 * square + 1.5 * cube,
        0.5 * t + 2.0 * square - 1.5 * cube,
        -0.5 * square + 0.5 * cube
    );
}

vec4 pixelAt(vec2 index) {
    vec2 bounded = clamp(index, vec2(0.0), uInputSize - vec2(1.0));
    return texture2D(uTexSampler, (bounded + vec2(0.5)) / uInputSize);
}

vec4 outsideRow(vec2 origin, vec4 weights) {
    return pixelAt(origin + vec2(-1.0, 0.0)) * weights.x
         + pixelAt(origin) * weights.y
         + pixelAt(origin + vec2(1.0, 0.0)) * weights.z
         + pixelAt(origin + vec2(2.0, 0.0)) * weights.w;
}

void main() {
    vec2 source = imageUv * uInputSize - vec2(0.5);
    vec2 origin = floor(source);
    vec2 fraction = fract(source);
    vec4 x = cubicWeights(fraction.x);
    vec4 y = cubicWeights(fraction.y);

    vec4 a = pixelAt(origin);
    vec4 b = pixelAt(origin + vec2(1.0, 0.0));
    vec4 c = pixelAt(origin + vec2(0.0, 1.0));
    vec4 d = pixelAt(origin + vec2(1.0, 1.0));
    vec4 middle0 = pixelAt(origin + vec2(-1.0, 0.0)) * x.x + a * x.y
                 + b * x.z + pixelAt(origin + vec2(2.0, 0.0)) * x.w;
    vec4 middle1 = pixelAt(origin + vec2(-1.0, 1.0)) * x.x + c * x.y
                 + d * x.z + pixelAt(origin + vec2(2.0, 1.0)) * x.w;

    vec4 reconstructed = outsideRow(origin + vec2(0.0, -1.0), x) * y.x
                       + middle0 * y.y + middle1 * y.z
                       + outsideRow(origin + vec2(0.0, 2.0), x) * y.w;
    // Clamp against the local range, so a high-contrast edge does not ring.
    // Use the actual sample range so linear/HDR values survive the scaler.
    gl_FragColor = clamp(reconstructed, min(min(a, b), min(c, d)), max(max(a, b), max(c, d)));
}
