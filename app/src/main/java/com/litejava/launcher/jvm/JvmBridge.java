#include <locale>
#include <string>

// This deliberate out-of-line libc++ call makes libc++_shared.so a DT_NEEDED
// dependency of liblitejava. Android therefore loads it into the app linker
// namespace before the embedded Java runtime is opened with dlopen().
extern "C" int litejava_cxx_runtime_anchor(void) {
    const std::string localeName = std::locale::classic().name();
    return localeName.empty() ? 0 : 1;
}
