window.uiShell = function uiShell() {
  return {
    sidebarOpen: false,
    toggleSidebar() {
      this.sidebarOpen = !this.sidebarOpen;
    }
  };
};
