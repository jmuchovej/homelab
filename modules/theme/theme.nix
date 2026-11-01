{
  den.aspects.theme = {
    programs.zed-editor = {
      extensions = [
        # themes
        "catppuccin"
        "catppuccin-blur"
        "nvim-nightfox"
        "flexoki-themes"

        # icons
        "catppuccin-icons"
        "charmed-icons"
        "vscode-icons"
        "colored-zed-icons-theme"
        "jetbrains-new-ui-icons"
        "material-icon-theme"
      ];
      userSettings = {
        theme = {
          light = "Flexoki Light";
          dark = "Flexoki Dark";
          mode = "system";
        };
        icon_theme = {
          dark = "Soft Charmed Icons";
          light = "Light Charmed Icons";
          mode = "system";
        };
      };
    };

    programs.ghostty = {
      settings = {
        theme = "dark:Flexoki Dark,light:Flexoki Light";
      };
    };
  };
}
