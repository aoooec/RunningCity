import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

describe("client contract test foundation", () => {
  it("renders React in a browser-like environment", () => {
    render(<button type="button">러닝 시작</button>);

    expect(screen.getByRole("button", { name: "러닝 시작" })).toBeTruthy();
  });
});
