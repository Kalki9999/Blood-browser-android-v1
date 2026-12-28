#include <jni.h>
#include <stdlib.h>
#include "browser.h"

// Preserve standard UTF-8, embedded NULs, and arbitrary HTTP response bytes.
// No callbacks, retained references or pinned arrays across native work.
JNIEXPORT jbyteArray JNICALL Java_com_blood_browser_Core_run(
        JNIEnv *env, jclass cls, jint op, jbyteArray data, jbyteArray arg, jbyteArray encoding) {
    (void) cls;
    const size_t capacity = op >= 5 ? 4194304 : 1048576;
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
    uint64_t n = 0;
    switch (op) {
        case 0: n = browser_init(out, capacity); break;
        case 1: n = navigate_url(bytes[0], sizes[0], out, capacity); break;
        case 2: n = get_ui_state_json(bytes[0], sizes[0], bytes[1], sizes[1], out, capacity); break;
        case 3: n = toggle_burner_tab(bytes[0], sizes[0], out, capacity); break;
        case 4: n = session_store(bytes[0], sizes[0], bytes[1], sizes[1], out, capacity); break;
        case 5: case 6:
            n = browser_read(bytes[0], sizes[0], bytes[1], sizes[1], bytes[2], sizes[2], op == 6, out, capacity);
            break;
    }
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

JNIEXPORT jboolean JNICALL Java_com_blood_browser_Core_blocked(JNIEnv *env, jclass cls, jbyteArray host) {
    (void)cls;
    uint8_t key[256];
    jsize n = (*env)->GetArrayLength(env, host);
    if (n <= 0 || n > sizeof key) return JNI_TRUE;
    (*env)->GetByteArrayRegion(env, host, 0, n, (jbyte *)key);
    if ((*env)->ExceptionCheck(env)) return JNI_TRUE;
    int deny = check_request_shield(key, n) || blood_last_trap_code();
    blood_thread_leave();
    return deny ? JNI_TRUE : JNI_FALSE;
}
