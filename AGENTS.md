# Repository Guidelines

## Project Structure & Module Organization

This repository is currently an empty project directory. No application code, tests, assets, or dependency manifests are present. As implementation begins, group source code by feature or service and document the chosen layout in `README.md`.

Suggested directories, where applicable:

- `src/`: application source code.
- `tests/`: automated tests mirroring source modules.
- `docs/`: architecture notes and setup instructions.
- `scripts/`: repeatable development and maintenance commands.

Create directories when they are needed; avoid empty scaffolding.

## Build, Test, and Development Commands

No build, test, or local development commands are configured yet. When introducing a language or framework, include its dependency manifest and document exact installation, run, build, and test commands in `README.md`. Prefer repository-managed scripts over undocumented local commands. Commit lockfiles when supported by the selected package manager.

## Coding Style & Naming Conventions

No formatter, linter, or language-specific style is established. Configure standard tooling for the chosen stack when adding the first implementation. Use consistent indentation within each language and avoid unrelated formatting changes. Choose descriptive names for modules, functions, and variables; keep filenames consistent with the language's conventions.

## Testing Guidelines

No testing framework or coverage threshold is configured. Add tests alongside new behavior and regression tests for bug fixes. Use descriptive test names that state the scenario and expected outcome. Keep tests deterministic and independent of live banking services or real customer data. Document the test command before requesting review.

## Commit & Pull Request Guidelines

There is no Git history available to establish existing commit conventions. Use concise, imperative subjects such as `Add account balance model`, and keep commits focused on one change.

Pull requests should explain the purpose, summarize behavior changes, and record validation performed. Link relevant issues and include screenshots for visible interface changes. Explicitly identify checks that could not be run.

## Security & Configuration

Never commit credentials, private keys, or customer financial data. Use synthetic fixtures and environment variables for configuration. If configuration files are introduced, provide a sanitized example and exclude local secrets from version control.
