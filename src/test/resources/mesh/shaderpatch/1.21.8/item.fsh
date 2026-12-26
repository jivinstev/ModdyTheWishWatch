#version 150
// a stand-in written for MeshShaderPackTest: the shape J4's patch needs, none of Mojang's code
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;
void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
    fragColor = color;
}
