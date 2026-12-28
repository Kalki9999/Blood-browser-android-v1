#include <jni.h>
#include <stdlib.h>
#include "reader.h"

// Preserve standard UTF-8, embedded NULs, and arbitrary HTTP response bytes.
// No callbacks, retained references or pinned arrays across native work.
JNIEXPORT jbyteArray JNICALL Java_dev_blood_browser_Reader_run(
        JNIEnv *env, jclass cls, jint op, jbyteArray data, jbyteArray arg, jbyteArray encoding) {
    (void) cls;
    const size_t capacity = 4 * 1024 * 1024;
    jbyteArray result = NULL;
    jbyteArray inputs[] = { data, arg, encoding };
    uint8_t *bytes[3] = { NULL };
    jsize sizes[3];
    uint8_t *out = malloc(capacity);
    if (!out) return NULL;
    for (int i = 0; i < 3; i++) {
        sizes[i] = (*env)->GetArrayLength(env, inputs[i]);
        bytes[i] = malloc((size_t)sizes[i] + 1);
        if (!bytes[i]) goto done;
        (*env)->GetByteArrayRegion(env, inputs[i], 0, sizes[i], (jbyte *) bytes[i]);
        if ((*env)->ExceptionCheck(env)) goto done;
    }
    uint64_t n = blood_mobile(op, bytes[0], sizes[0], bytes[1], sizes[1],
                              bytes[2], sizes[2], out, capacity);
    int failed = blood_last_trap_code();
    blood_thread_leave();
    if (!failed && n && n <= capacity) {
        result = (*env)->NewByteArray(env, (jsize)n);
        if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize)n, (jbyte *)out);
    }
done:
    for (int i = 0; i < 3; i++) free(bytes[i]);
    free(out);
    return result;
}
