#ifndef LULL_CORE_H
#define LULL_CORE_H

/// Runs one JSON request and returns a JSON reply. Never returns NULL.
/// Release the reply with lull_free.
char *lull_call(const char *request);
void lull_free(char *reply);

#endif
