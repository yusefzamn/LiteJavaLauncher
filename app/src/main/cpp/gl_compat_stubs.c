/*
 * No-op legacy GL 3.3 packed-vertex entry points that NG-GL4ES does not export.
 * LWJGL loads these first and, if any is missing, skips the whole GL 3.3 core
 * group (glVertexAttribDivisor, samplers, ...). Minecraft never calls them.
 * This library also links to libng_gl4es.so, so all real GL symbols resolve
 * through it.
 */
#define STUB(name) __attribute__((visibility("default"))) void name(void) {}

STUB(glTexCoordP1ui)
STUB(glTexCoordP2ui)
STUB(glTexCoordP3ui)
STUB(glTexCoordP4ui)
STUB(glTexCoordP1uiv)
STUB(glTexCoordP2uiv)
STUB(glTexCoordP3uiv)
STUB(glTexCoordP4uiv)
STUB(glMultiTexCoordP1ui)
STUB(glMultiTexCoordP2ui)
STUB(glMultiTexCoordP3ui)
STUB(glMultiTexCoordP4ui)
STUB(glMultiTexCoordP1uiv)
STUB(glMultiTexCoordP2uiv)
STUB(glMultiTexCoordP3uiv)
STUB(glMultiTexCoordP4uiv)
STUB(glNormalP3ui)
STUB(glNormalP3uiv)
STUB(glColorP3ui)
STUB(glColorP4ui)
STUB(glColorP3uiv)
STUB(glColorP4uiv)
STUB(glSecondaryColorP3ui)
STUB(glSecondaryColorP3uiv)
