package mihon.baselineprofile

/**
 * Physical-device-only measurements. These are intentionally unimplemented.
 *
 * Fold/unfold transitions need Bryan's Motorola Razr Fold.
 * Page-curl (WebGPU) feel needs a physical panel and human observation.
 * Battery drain needs a physical Razr Fold or TCL NXTPAPER session.
 *
 * Do not invent emulator stand-ins for these. When a device run is scheduled,
 * add Macrobenchmark journeys here and keep the results labeled with the
 * device model.
 *
 * TODO(device): fold/unfold while the reader is open; record frame timing and
 * whether the current page is preserved.
 * TODO(device): WebGPU page-curl gesture timing and dropped frames on Razr Fold.
 * TODO(device): battery drain over a fixed synthetic reading session.
 */
internal object DeviceOnlyPerfHooks
