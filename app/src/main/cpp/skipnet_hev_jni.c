/*
 * SkipNetMobile - JNI bridge to hev-socks5-tunnel.
 *
 * This is an independent bridge written for SkipNetMobile. It calls the public
 * MIT-licensed hev-socks5-tunnel API (hev-main.h) and does not reuse the JNI
 * class shipped by the upstream project.
 */

#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "hev-main.h"

typedef struct {
    char *path;
    int fd;
} StartArgs;

static atomic_int g_running;
static int g_joinable;
static pthread_t g_thread;
static pthread_mutex_t g_mutex = PTHREAD_MUTEX_INITIALIZER;

static void *tunnel_thread(void *data)
{
    StartArgs *args = (StartArgs *)data;

    hev_socks5_tunnel_main(args->path, args->fd);

    atomic_store_explicit(&g_running, 0, memory_order_release);
    free(args->path);
    free(args);
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_com_skipnet_mobile_dpi_HevTunnel_nativeStart(JNIEnv *env, jobject thiz,
                                                  jstring config_path,
                                                  jint fd)
{
    const char *chars;
    StartArgs *args;
    jboolean result = JNI_FALSE;

    (void)thiz;
    pthread_mutex_lock(&g_mutex);

    if (atomic_load_explicit(&g_running, memory_order_acquire)) {
        goto exit;
    }
    if (g_joinable) {
        pthread_join(g_thread, NULL);
        g_joinable = 0;
    }

    chars = (*env)->GetStringUTFChars(env, config_path, NULL);
    if (!chars) {
        goto exit;
    }

    args = (StartArgs *)calloc(1, sizeof(*args));
    if (!args) {
        (*env)->ReleaseStringUTFChars(env, config_path, chars);
        goto exit;
    }
    args->path = strdup(chars);
    args->fd = (int)fd;
    (*env)->ReleaseStringUTFChars(env, config_path, chars);

    if (!args->path) {
        free(args);
        goto exit;
    }

    atomic_store_explicit(&g_running, 1, memory_order_release);
    if (pthread_create(&g_thread, NULL, tunnel_thread, args) != 0) {
        atomic_store_explicit(&g_running, 0, memory_order_release);
        free(args->path);
        free(args);
        goto exit;
    }

    g_joinable = 1;
    result = JNI_TRUE;

exit:
    pthread_mutex_unlock(&g_mutex);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_skipnet_mobile_dpi_HevTunnel_nativeStop(JNIEnv *env, jobject thiz)
{
    int res = 0;

    (void)env;
    (void)thiz;
    pthread_mutex_lock(&g_mutex);

    if (!g_joinable) {
        pthread_mutex_unlock(&g_mutex);
        return JNI_FALSE;
    }
    if (atomic_load_explicit(&g_running, memory_order_acquire)) {
        hev_socks5_tunnel_quit();
    }
    res = pthread_join(g_thread, NULL);
    g_joinable = 0;
    atomic_store_explicit(&g_running, 0, memory_order_release);

exit:
    pthread_mutex_unlock(&g_mutex);
    return res == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_skipnet_mobile_dpi_HevTunnel_nativeIsRunning(JNIEnv *env, jobject thiz)
{
    (void)env;
    (void)thiz;
    return atomic_load_explicit(&g_running, memory_order_acquire) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlongArray JNICALL
Java_com_skipnet_mobile_dpi_HevTunnel_nativeStats(JNIEnv *env, jobject thiz)
{
    size_t tx_packets = 0, rx_packets = 0, tx_bytes = 0, rx_bytes = 0;
    jlong values[4];
    jlongArray result;

    (void)thiz;
    hev_socks5_tunnel_stats(&tx_packets, &tx_bytes, &rx_packets, &rx_bytes);

    values[0] = (jlong)tx_packets;
    values[1] = (jlong)tx_bytes;
    values[2] = (jlong)rx_packets;
    values[3] = (jlong)rx_bytes;

    result = (*env)->NewLongArray(env, 4);
    if (result) {
        (*env)->SetLongArrayRegion(env, result, 0, 4, values);
    }
    return result;
}
