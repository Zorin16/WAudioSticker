#include <jni.h>
#include <string>
#include <vector>
#include <cstdlib>
#include "node.h"

extern "C" JNIEXPORT jint JNICALL
Java_com_stiksound_studio_service_WhatsAppEngineService_startNodeWithArguments(
        JNIEnv *env,
        jobject /* this */,
        jobjectArray arguments,
        jstring dataDir) {

    const char *dataDirChars = env->GetStringUTFChars(dataDir, nullptr);
    setenv("STIKSOUND_DATA_DIR", dataDirChars, 1);
    std::string tmpPath = std::string(dataDirChars) + "/tmp";
    setenv("TMPDIR", tmpPath.c_str(), 1);
    setenv("TMP", tmpPath.c_str(), 1);
    setenv("TEMP", tmpPath.c_str(), 1);
    env->ReleaseStringUTFChars(dataDir, dataDirChars);

    jsize argument_count = env->GetArrayLength(arguments);
    int c_arguments_size = 0;
    for (int i = 0; i < argument_count; i++) {
        auto arg = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *str = env->GetStringUTFChars(arg, nullptr);
        c_arguments_size += strlen(str) + 1;
        env->ReleaseStringUTFChars(arg, str);
    }

    char *args_buffer = (char *) calloc(c_arguments_size, sizeof(char));
    std::vector<char *> argv(argument_count);
    char *current = args_buffer;

    for (int i = 0; i < argument_count; i++) {
        auto arg = (jstring) env->GetObjectArrayElement(arguments, i);
        const char *str = env->GetStringUTFChars(arg, nullptr);
        argv[i] = current;
        strcpy(current, str);
        current += strlen(str) + 1;
        env->ReleaseStringUTFChars(arg, str);
    }

    int result = node::Start(argument_count, argv.data());
    free(args_buffer);
    return result;
}
