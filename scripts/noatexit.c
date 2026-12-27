/* no-op __cxa_thread_atexit_impl / __cxa_thread_atexit.
 * Preloaded into the emulated x86_64 GameServer to skip thread-local
 * destructor registration, which otherwise recurses inside box64's emulated
 * glibc and crashes with SIGSEGV. */
int __cxa_thread_atexit_impl(void (*dtor)(void*), void* obj, void* dso) {
    (void)dtor; (void)obj; (void)dso;
    return 0;
}
int __cxa_thread_atexit(void (*dtor)(void*), void* obj, void* dso) {
    return __cxa_thread_atexit_impl(dtor, obj, dso);
}