export class Nav {
  constructor(app) {
    this.app = app;
    this.trap = history.state?.reedux === 1;
    this.ignore = 0;
    addEventListener("popstate", () => this.onPop());
    addEventListener("pointerup", () => this.sync(), true);
    addEventListener("keyup", () => this.sync(), true);
  }

  sync() {
    const want = this.app.canGoBack();
    if (want && !this.trap) {
      if (navigator.userActivation && !navigator.userActivation.hasBeenActive) return;
      history.pushState({ reedux: 1 }, "");
      this.trap = true;
    } else if (!want && this.trap) {
      this.trap = false;
      this.ignore++;
      history.back();
    }
  }

  onPop() {
    if (this.ignore) {
      this.ignore--;
      return;
    }
    if (history.state?.reedux === 1) {
      this.trap = true;
      this.sync();
      return;
    }
    this.trap = false;
    this.app.back();
    this.sync();
  }
}
