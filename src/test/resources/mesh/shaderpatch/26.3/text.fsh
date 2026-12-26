#version 330
#extension GL_ARB_separate_shader_objects : require
// a stand-in written for MeshShaderPackTest: the shape J4's patch needs, none of Mojang's code
#include <minecraft:oit.glsl>
uniform sampler2D Sampler0;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif
void main() {
    fragColor = texture(Sampler0, texCoord0) * vertexColor;
}
