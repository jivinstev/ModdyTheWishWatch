#version 330
// a stand-in written for MeshShaderPackTest: the anchors J3's patch needs, none of Mojang's code
in vec3 Position;
in vec4 Color;
out vec4 vertexColor;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;
}
