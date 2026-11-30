#pragma once
#include "Epidemic/Game/Composition/game_ui.h"
#include <filesystem>
#include <memory>
#include <span>

namespace epidemic::runtime::presentation {
class Renderer;
}

namespace epidemic::game::editor {
// Native rendering adapter: no editor widgets, VM or gameplay clock.
class GameUiPresenter final {
  public:
    GameUiPresenter();
    ~GameUiPresenter();
    GameUiPresenter(const GameUiPresenter &) = delete;
    GameUiPresenter &operator=(const GameUiPresenter &) = delete;
    void Set(std::filesystem::path root, composition::ui::Frame frame);
    // Upload completed resources before Renderer::Begin starts command recording.
    void Pump(runtime::presentation::Renderer &);
    void Draw(runtime::presentation::Renderer &, float width, float height);
    [[nodiscard]] std::uint64_t Pick(double x, double y, double width, double height,
                                     bool decorative = false) const;
    [[nodiscard]] std::array<double, 2> Point(double x, double y, double width,
                                              double height) const;
    void Selection(std::vector<std::uint64_t> ids, std::array<double, 5> draft = {});
    void View(double zoom, double pan_x, double pan_y);
    [[nodiscard]] std::size_t ResourceCount() const;
    [[nodiscard]] std::array<std::size_t, 2> FontStatus() const;

  private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};
} // namespace epidemic::game::editor
