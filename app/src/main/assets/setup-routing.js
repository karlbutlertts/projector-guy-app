(function () {
  if (window._pgSetupHook || typeof selectModel !== 'function') return;
  const original = selectModel;
  window._pgSetupHook = true;
  selectModel = function (model) {
    const session = typeof loadSession === 'function' ? loadSession() : false;
    const activated = session === true || Number(session) > Date.now();
    const bridge = window.AndroidBridge;
    if (activated && bridge) {
      if (model === '360' && typeof bridge.has360Optimisation === 'function'
          && bridge.has360Optimisation() && typeof bridge.start360Setup === 'function') {
        saveModel(model);
        bridge.start360Setup(localStorage.getItem('xbj_username') || '');
        return;
      }
      if (model === 'a5pro' && typeof bridge.hasNavigationSoundControl === 'function'
          && bridge.hasNavigationSoundControl() && typeof bridge.startA5Setup === 'function') {
        saveModel(model);
        bridge.startA5Setup(localStorage.getItem('xbj_username') || '');
        return;
      }
    }
    return original.apply(this, arguments);
  };
})();
