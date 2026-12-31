#!/bin/bash
# Optional Linux filesystem sandbox. Install as root-owned mode 0755, outside every repository.
# bwrap must be available. Configure paths here for the installation before enabling the wrapper.
set -euo pipefail
work_directory="$(realpath -e -- "$1")"
shift
work_root=/var/lib/component-hub/preview-runtime
tool_root=/opt/component-hub-toolchains
io_directory="$(realpath -e -- "${COMPONENT_HUB_PREVIEW_IO:?}")"
case "$io_directory/" in /tmp/component-hub-*/) ;; *) echo 'Preview IO directory outside configured temporary root' >&2; exit 64 ;; esac
case "$work_directory/" in "$work_root/"*) ;; *) echo 'Preview work directory outside configured runtime root' >&2; exit 64 ;; esac
[[ -d "$work_directory" && -d "$tool_root" ]] || exit 64
args=(--die-with-parent --new-session --unshare-pid --unshare-ipc --unshare-uts --cap-drop ALL --proc /proc --dev /dev --tmpfs /tmp)
for system_path in /usr /bin /sbin /lib /lib64 /etc/ssl/certs /etc/pki /etc/alternatives /etc/resolv.conf /etc/hosts /etc/nsswitch.conf; do
  if [[ -e "$system_path" ]]; then args+=(--ro-bind "$system_path" "$system_path"); fi
done
# Preserve paths so the selected Node/package-manager binaries keep their absolute locations.
args+=(--ro-bind "$tool_root" "$tool_root" --bind "$work_directory" "$work_directory" --chdir "$work_directory")
args+=(--bind "$io_directory" "$io_directory")
# Keep npm credentials limited to the build registry. The file must be outside the repository.
if [[ -n "${npm_config_userconfig:-}" ]]; then args+=(--ro-bind "$npm_config_userconfig" "$npm_config_userconfig"); fi
exec /usr/bin/bwrap "${args[@]}" --setenv HOME /tmp --setenv npm_config_cache /tmp/npm-cache --setenv YARN_CACHE_FOLDER /tmp/yarn-cache -- "$@"
