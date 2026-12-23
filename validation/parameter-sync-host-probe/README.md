# parameter-sync-host-probe

Host-behaviour probe for `parameter-sync`: verifies transactional multi-parameter writes through `AuthoringTransactionService.execute` and live `ParameterValueEvent.On` delivery on a real Cubism Editor host.

Run `./build.sh` to compile. A real Cubism Editor host is required.
