FROM clamav/clamav-debian:1.4
# Fail rather than silently treating content beyond scanning limits as clean.
# Blocking reload avoids holding two signature databases during a refresh.
RUN printf '\nAlertExceedsMax yes\nStreamMaxLength 6M\nMaxFileSize 6M\nMaxScanSize 50M\nMaxFiles 1000\nMaxRecursion 16\nMaxScanTime 15000\nConcurrentDatabaseReload no\n' >> /etc/clamav/clamd.conf
