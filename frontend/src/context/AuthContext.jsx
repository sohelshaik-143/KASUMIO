import React, { createContext, useContext, useState, useEffect } from 'react';
import { authApi } from '../api/authApi';
import api from '../api/client';

const AuthContext = createContext(null);

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(() => {
    try {
      const saved = localStorage.getItem('kasumio_user');
      return saved ? JSON.parse(saved) : null;
    } catch {
      return null;
    }
  });

  const [token, setToken] = useState(() => {
    try {
      return localStorage.getItem('kasumio_token');
    } catch {
      return null;
    }
  });

  const [loading, setLoading] = useState(() => {
    try {
      const isAdminPath = typeof window !== 'undefined' && window.location.pathname.startsWith('/admin');
      return !!localStorage.getItem('kasumio_token') || isAdminPath;
    } catch {
      return false;
    }
  });

  useEffect(() => {
    const initAuth = async () => {
      const isAdminPath = typeof window !== 'undefined' && window.location.pathname.startsWith('/admin');
      if (isAdminPath) {
        try {
          const res = await api.get('/admin/session');
          setUser({
            id: res.data.userId,
            email: res.data.email,
            role: 'ADMIN',
            adminRole: res.data.roleName,
            permissions: res.data.permissions,
          });
        } catch {
          setUser(null);
        } finally {
          setLoading(false);
        }
        return;
      }

      const storedToken = localStorage.getItem('kasumio_token');
      if (storedToken) {
        try {
          const userData = await authApi.getMe();
          setUser(userData);
          localStorage.setItem('kasumio_user', JSON.stringify(userData));
        } catch (err) {
          console.error('Session validation failed:', err);
          logout();
        }
      }
      setLoading(false);
    };

    initAuth();
  }, []);

  const login = async (email, password, totpCode) => {
    const payload = totpCode ? { email, password, totpCode } : { email, password };
    const data = await authApi.login(payload);
    localStorage.setItem('kasumio_token', data.token);
    localStorage.setItem('kasumio_user', JSON.stringify(data.user));
    setToken(data.token);
    setUser(data.user);
    return data.user;
  };

  const setAdminAuthenticated = (adminData) => {
    // Admin session is stored in an HttpOnly cookie, never localStorage
    localStorage.removeItem('kasumio_token');
    localStorage.removeItem('kasumio_user');
    setToken(null);
    setUser({
      email: adminData.email,
      role: 'ADMIN',
      amr: adminData.amr || [],
    });
  };

  const register = async (formData) => {
    const data = await authApi.register(formData);
    if (data.token) {
      localStorage.setItem('kasumio_token', data.token);
      localStorage.setItem('kasumio_user', JSON.stringify(data.user));
      setToken(data.token);
      setUser(data.user);
    }
    return data.user;
  };

  const logout = async () => {
    const wasAdmin = (user?.role || '').toUpperCase() === 'ADMIN';
    localStorage.removeItem('kasumio_token');
    localStorage.removeItem('kasumio_user');
    setToken(null);
    setUser(null);
    if (wasAdmin) {
      try {
        await api.post('/admin/logout');
      } catch {
        // Ignore logout network error
      }
    }
  };

  const refreshUser = async () => {
    try {
      const userData = await authApi.getMe();
      setUser(userData);
      localStorage.setItem('kasumio_user', JSON.stringify(userData));
    } catch (err) {
      console.error('Failed to refresh user data:', err);
    }
  };

  const roleUpper = (user?.role || '').toUpperCase();
  const isStudent = roleUpper === 'STUDENT' || roleUpper === 'ROLE_STUDENT';
  const isRecruiter = roleUpper === 'RECRUITER' || roleUpper === 'ROLE_RECRUITER';
  const isVerifier = roleUpper === 'VERIFIER' || roleUpper === 'ROLE_VERIFIER';
  const isAdmin = roleUpper === 'ADMIN' || roleUpper === 'ROLE_ADMIN';

  return (
    <AuthContext.Provider value={{
      user,
      token,
      loading,
      login,
      setAdminAuthenticated,
      register,
      logout,
      refreshUser,
      isStudent,
      isRecruiter,
      isVerifier,
      isAdmin
    }}>
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};
