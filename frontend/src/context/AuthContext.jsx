import React, { createContext, useContext, useState, useEffect } from 'react';
import { authApi } from '../api/authApi';

const AuthContext = createContext(null);

const isDemoUser = (u) => {
  if (!u) return false;
  const email = (u.email || '').toLowerCase();
  const name = (u.fullName || '').toLowerCase();
  return email === 'student@kasumio.com' || email === 'recruiter@kasumio.com' || email.includes('demo') || name.includes('demo');
};

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(() => {
    try {
      const saved = localStorage.getItem('kasumio_user');
      if (saved) {
        const parsed = JSON.parse(saved);
        if (isDemoUser(parsed)) {
          localStorage.removeItem('kasumio_token');
          localStorage.removeItem('kasumio_user');
          return null;
        }
        return parsed;
      }
      return null;
    } catch {
      return null;
    }
  });

  const [token, setToken] = useState(() => {
    try {
      const savedUser = localStorage.getItem('kasumio_user');
      if (savedUser && isDemoUser(JSON.parse(savedUser))) {
        return null;
      }
      return localStorage.getItem('kasumio_token');
    } catch {
      return null;
    }
  });

  const [loading, setLoading] = useState(() => {
    try {
      const storedToken = localStorage.getItem('kasumio_token');
      const savedUser = localStorage.getItem('kasumio_user');
      if (!storedToken || (savedUser && isDemoUser(JSON.parse(savedUser)))) {
        return false;
      }
      return true;
    } catch {
      return false;
    }
  });

  useEffect(() => {
    const initAuth = async () => {
      const storedToken = localStorage.getItem('kasumio_token');
      const savedUser = localStorage.getItem('kasumio_user');
      try {
        if (savedUser && isDemoUser(JSON.parse(savedUser))) {
          logout();
          setLoading(false);
          return;
        }
      } catch {}

      if (storedToken) {
        try {
          const userData = await authApi.getMe();
          if (isDemoUser(userData)) {
            logout();
          } else {
            setUser(userData);
            localStorage.setItem('kasumio_user', JSON.stringify(userData));
          }
        } catch (err) {
          console.error('Session validation failed:', err);
          logout();
        }
      }
      setLoading(false);
    };

    initAuth();
  }, []);

  const login = async (email, password) => {
    const data = await authApi.login({ email, password });
    localStorage.setItem('kasumio_token', data.token);
    localStorage.setItem('kasumio_user', JSON.stringify(data.user));
    setToken(data.token);
    setUser(data.user);
    return data.user;
  };

  const register = async (formData) => {
    const data = await authApi.register(formData);
    localStorage.setItem('kasumio_token', data.token);
    localStorage.setItem('kasumio_user', JSON.stringify(data.user));
    setToken(data.token);
    setUser(data.user);
    return data.user;
  };

  const logout = () => {
    localStorage.removeItem('kasumio_token');
    localStorage.removeItem('kasumio_user');
    setToken(null);
    setUser(null);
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
  const isAdmin = roleUpper === 'ADMIN' || roleUpper === 'ROLE_ADMIN';

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        loading,
        login,
        register,
        logout,
        refreshUser,
        isStudent,
        isRecruiter,
        isAdmin,
      }}
    >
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
