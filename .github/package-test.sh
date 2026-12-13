#!/usr/bin/env bash
# Called by projection-tools' ci/build.sh: svc/fw.sh against a fake iptables, in the unit's shell (mksh), and
# SoftapEntry's softap.conf writer (the job has a JDK).
set -euo pipefail
EWF_SH=mksh bash native/tests/ewf_fw_test.sh
bash native/tests/softap_test.sh
