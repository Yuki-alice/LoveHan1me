#version 100
attribute vec4 aFramePosition;
varying highp vec2 imageUv;

void main() {
    gl_Position = aFramePosition;
    imageUv = (aFramePosition.xy + vec2(1.0)) * 0.5;
}
