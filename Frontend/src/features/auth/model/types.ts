// src/features/auth/model/types.ts

export type LoginBody = {
  email: string;
  password: string;
};

export type LoginResponse = {
  userId: number;
  userNickname: string | null;
  userCode: string;
  totalexp: number;
  accessToken: string;
  tokenType: "Bearer";
  accessTokenExpiresAt: string;
};

export type SignupBody = {
  email: string;
  password: string;
  passwordConfirm: string;
};

export type CheckEmailResponse = {
  exists: boolean;
};
