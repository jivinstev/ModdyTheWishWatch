#version 150
// a stand-in written for MeshShaderPackTest: the shape J4's patch needs, none of Mojang's code
#moj_import <minecraft:fog.glsl>
uniform sampler2D Sampler0;
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;
void main() {
    fragColor = texture(Sampler0, texCoord0) * vertexColor;
}
