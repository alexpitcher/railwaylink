
## Testing against the real BorderLink
The ordinary build never has BorderLink on its classpath. CI's **Interop** job builds BorderLink from the commit in `ci/borderlink.sha` and runs the GameTests with it loaded
(`./gradlew runGameTestServer -PborderlinkJar=<path to borderlink jar>`; the jar is deobfuscated like MTR and is a runtime-only dependency). `BorderLinkInteropGameTests` then fails if
BorderLink is missing or if any accessor RailwayLink reflects on (`BorderLinkCountries.verifyContract`) has changed; without the property it logs that it does not apply and does nothing.
To move to a newer BorderLink, change the SHA in `ci/borderlink.sha` in a PR and see the job pass.
