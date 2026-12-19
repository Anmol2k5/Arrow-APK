# Third-party notices

Arrow keeps its own name, branding and repository license. No Freedive or
Agentic Product Starter source, assets, character, authentication code or
shell commands are distributed by this update. They were read as architecture
references only. Their original copyright/license notices are in the linked
repositories; if code is later copied or adapted, its license text and
copyright notices must accompany that code.

| Reference | Revision / license | Use |
| --- | --- | --- |
| [Freedive](https://github.com/LarryWg/freedive/tree/d1e666ce5cb746664aa96237515988d796b8e671) | `d1e666ce5cb746664aa96237515988d796b8e671`, MIT, copyright © 2026 Larry Wang ([license](https://github.com/LarryWg/freedive/blob/d1e666ce5cb746664aa96237515988d796b8e671/LICENSE)) | Guide scope, freshness, deterministic matching, local task state, placement and communication lifecycle ideas. |
| [Agentic Product Starter](https://github.com/erumkatzwan/agentic-product-starter) | MIT, copyright © 2026 Erum Awan ([license](https://github.com/erumkatzwan/agentic-product-starter/blob/main/LICENSE)) | Dependency-aware work lanes and regression testing ideas; no setup scripts or backend adopted. |
| [Google ML Kit Prompt API](https://developers.google.com/ml-kit/genai/prompt/android/get-started) | Optional `com.google.mlkit:genai-prompt:1.0.0` with [ML Kit terms](https://developers.google.com/ml-kit/terms); not MIT | Contract for Gemini Nano on compatible Android AICore devices. The default pipeline does not include this dependency. Android supplies the model; no model weights are shipped. |

Existing runtime dependencies (Expo, React Native, Google ML Kit OCR and
other recorded dependencies) retain their own licenses and notices. Model
provider APIs are separate services with their own terms and access
requirements. See lockfiles/Gradle for package versions and
[provenance](docs/PROVENANCE.md) for earlier reference repositories.
