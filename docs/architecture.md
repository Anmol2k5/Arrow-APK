# Android assistant architecture

- Guest use and local content are independent of provider credentials, the
  optional PC companion and remote account identity.
- Phone workflow proposals are inert until reviewed. The JS bridge accepts
  a fresh, single-use launch review. Native policy checks scope and observable
  outcomes. Unknown, ambiguous, sensitive or changed targets fail closed.
- Local visual hints require an authorized window. The request owns its
  frame through icon processing and asynchronous OCR. Scope and freshness
  are checked before publishing hints; a hint is never an approval.
- Dynamic Island producer ownership is independent of meter updates. Stop
  cancels current producers but does not undo completed operations.
- Memory cards are explicitly saved local notes. They don't execute actions
  or get automatically added to provider requests.
- Release CI builds Standard, Nano and Overlay separately. Controlled
  Android fixtures are not proof of support for third-party apps.
