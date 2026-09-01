// src/pages/login/index.tsx
import { FormEvent, useState } from "react";
import { useNavigate } from "react-router-dom";
import CommonButton from "@/shared/ui/CommonButton";
import { login } from "@/features/auth/api/auth";
import { useAuthStore } from "@/features/auth/model/useAuthStore";

const LoginPage = () => {
  const navigate = useNavigate();
  const setSession = useAuthStore((s) => s.setSession);

  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      const res = await login({ email, password });
      const d = res.data;
      const userInfo = {
        userId: d.userId,
        nickname: d.userNickname ?? null,
        userCode: d.userCode,
        totalExp: d.totalexp,
      };
      // store in zustand
      setSession(userInfo, d.accessToken, d.accessTokenExpiresAt);

      const nextPath = userInfo.nickname ? "/" : "/nickname";
      navigate(nextPath, { replace: true });
    } catch (err: any) {
      const msg = err?.response?.data?.message || err.message || "로그인에 실패했습니다.";
      setError(msg);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="bg-section-bg flex min-h-screen w-full items-center justify-center px-6">
      <div className="w-full max-w-xs">
        <h1 className="text-game-title text-custom-white mb-10 text-center">RunningCity - Login</h1>

        <form onSubmit={onSubmit} className="space-y-6">
          <label className="block">
            <input
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="이메일을 입력하세요"
              className="text-custom-white placeholder:text-custom-gray border-custom-gray/60 w-full border-b bg-transparent py-3 outline-none"
              autoComplete="email"
              required
            />
          </label>
          <label className="block">
            <input
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="비밀번호를 입력하세요"
              className="text-custom-white placeholder:text-custom-gray border-custom-gray/60 w-full border-b bg-transparent py-3 outline-none"
              autoComplete="current-password"
              required
            />
          </label>

          {error && (
            <p className="text-desc text-accent-red text-center" role="alert">
              {error}
            </p>
          )}

          <CommonButton type="submit" variant="outline" disabled={loading}>
            {loading ? "요청 중..." : "로그인"}
          </CommonButton>
        </form>
      </div>
    </div>
  );
};

export default LoginPage;
