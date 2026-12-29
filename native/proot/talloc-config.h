/* Hand-written config.h for compiling talloc.c standalone
 * (static, bionic) in build.sh.  Feature set = what bionic
 * actually provides; version macros must match the pinned
 * talloc tarball. */
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_STDBOOL_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_UNISTD_H 1
#define HAVE_STRING_H 1
#define HAVE_STRINGS_H 1
#define HAVE_LIMITS_H 1
#define HAVE_DECL_EWOULDBLOCK 1
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#define HAVE_VA_COPY 1
#define HAVE_INTPTR_T 1
#define HAVE_UINTPTR_T 1
#define HAVE_GETAUXVAL 1
#define HAVE_SYS_AUXV_H 1
#define HAVE_BOOL 1
#define HAVE_PTRDIFF_T 1
#define HAVE_USLEEP 1
#define HAVE_DLFCN_H 1
#define HAVE_DLOPEN 1
#define HAVE_DLSYM 1
#define HAVE_DLERROR 1
#define HAVE_DLCLOSE 1
#define HAVE_READLINK 1
#define HAVE_POLL 1
#define HAVE_GETPEEREID 1
#define HAVE_SETPROCTITLE 1
#define HAVE_SETPROCTITLE_INIT 1
#define TALLOC_BUILD_VERSION_MAJOR 2
#define TALLOC_BUILD_VERSION_MINOR 4
#define TALLOC_BUILD_VERSION_RELEASE 2
#define HAVE_MEMMOVE 1
#define HAVE_STRNLEN 1
#define HAVE_VSNPRINTF 1
#define HAVE_C99_VSNPRINTF 1
#define HAVE_SNPRINTF 1
#define HAVE_C99_SNPRINTF 1
