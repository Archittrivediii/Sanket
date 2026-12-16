# Prompts for Claude Code

Open a terminal in this folder, run `claude`, then paste one prompt at a time.

**1. Start**

```
Read CLAUDE.md and everything in docs/. Tell me about any contradiction or missing decision, then do T1 only and stop at its check.
```

**2. Range-test app**

```
Do T2. When it builds, give me exact steps to install it on two phones and what to look for.
```

**3. Each next task**

```
Do task T4 from docs/04-build-plan.md. Follow CLAUDE.md. Run the check, show me the result, commit, then stop.
```

Change the task number each time.

**4. When something fails on a phone**

```
On [phone model, Android version], task [number] failed. I did: [steps]. I expected: [result]. I saw: [result]. Log: [paste from Logcat]. Find the cause before changing code.
```

**5. Before submitting**

```
Review the whole repository against docs/01-requirements.md and the "never break" rules in CLAUDE.md. List what fails, most serious first. Do not change code yet.
```
