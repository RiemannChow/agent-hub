# Release and rollback

1. Download the successful **Docker** run's `deployment-<commit>` artifact for
   the chosen main commit. Match `revision.txt` to that commit and the published
   image digest. Keep a copy of the previous bundle and its configuration version.
   The source manifest is a template. For manual rendering from the repository
   root, set `IMAGE_DIGEST` to the approved registry digest and run
   `python3 .github/scripts/release_manifest.py > deployment.yaml`.
2. In a staging namespace, configure `agent-hub-secret` separately. Verify
   the model, SMS gateway, databases, local or Redis state and service limits.
   Use a dedicated approved data source and read-only business access. Keep
   the single replica while state is local. Do not run first-boot SQL against
   existing volumes. Back up SQL, MongoDB (including turn claims) and any other
   persistent stores together. Restore into clean storage and verify counts,
   history, ownership and recovery time before promotion.
3. From the extracted bundle, run `kubectl -n staging diff -f deployment.yaml -f service.yaml`
   and review changes. Apply the same files to staging, then run
   `kubectl -n staging rollout status deployment/agent-hub`. Check the running
   image against the digest. Keep each environment's secrets outside the bundle.
4. Use an HTTPS gateway in front of the internal Service. Disable SSE buffering,
   size idle timeouts for slow answers, and allow for base64 and JSON overhead
   on attachments. Verify a real SMS login, early tokens, a follow-up, stop,
   history, a valid near-limit upload and a provider outage. Run the
   [release acceptance checks](../eval/README.md#release-acceptance) on this
   exact revision. Record results, limits and the rollback owner.
5. Promote the same artifact only after acceptance. On failure stop admission,
   drain active turns, reapply the previous bundle with its matching configuration
   and verify rollout, login and history. Rehearse this in staging. Rolling back
   an image does not reverse a migration. Use a tested forward repair or reviewed
   restore plan for incompatible data changes. Never overwrite newer customer
   data with an unreviewed backup.
